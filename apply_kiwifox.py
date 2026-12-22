#!/usr/bin/env python3
"""Apply KiwiFox to a Firefox for Android source tree: runtime theme switching with an
in-app importer, bundled themes as assets, and the KiwiFox app identity.

Usage: apply_kiwifox.py <firefox-src-root> [app.json]

Replaces inject_theme.py (which hard-coded one theme per APK). Every edit to an upstream file
is anchored to text that exists in the upstream source; a missing anchor aborts with an error
instead of guessing. New files are copied from kiwifox-src/ and theme/*.json into assets.
Run on a pristine tree (local_build.sh does `git checkout -- .` first).
"""
import json
import re
import shutil
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
FENIX = "mobile/android/fenix/app/src/main"


class AnchorMissing(Exception):
    pass


def read(path: Path) -> str:
    with open(path, encoding="utf-8", newline="") as f:
        return f.read()


def write(path: Path, text: str) -> None:
    with open(path, "w", encoding="utf-8", newline="") as f:
        f.write(text)


def insert_after(text: str, anchor: str, addition: str, label: str) -> str:
    if text.count(anchor) != 1:
        raise AnchorMissing(f"{label}: expected 1 occurrence of {anchor!r}, found {text.count(anchor)}")
    return text.replace(anchor, anchor + addition)


def insert_before(text: str, anchor: str, addition: str, label: str) -> str:
    if text.count(anchor) != 1:
        raise AnchorMissing(f"{label}: expected 1 occurrence of {anchor!r}, found {text.count(anchor)}")
    return text.replace(anchor, addition + anchor)


def replace_once(text: str, old: str, new: str, label: str) -> str:
    if text.count(old) != 1:
        raise AnchorMissing(f"{label}: expected 1 occurrence of {old!r}, found {text.count(old)}")
    return text.replace(old, new)


PARAM_NAME = re.compile(r"^    (?:@\w+(?:\([^)\n]*\))?\s+)*(\w+)\s*:", re.M)


def wrap_function(text: str, header: str, private_name: str, label: str,
                  body, doc: str, overrides: dict | None = None) -> str:
    """Rename the upstream function that starts with `header` (for example "internal fun Homepage(\\n") to
    `private fun <private_name>(` and append a wrapper with the same name and the same parameter list, copied
    from upstream. `body(call)` returns the wrapper body around `call`, the call of the renamed function with
    every parameter passed by name (`overrides` maps a parameter to another argument expression).
    A parameter that Firefox adds or moves is then forwarded by itself (Firefox 160 added `showDivider` to
    BrowserToolbar, Firefox 161 added `onMiddleSearchBarVisibilityChanged` to Homepage)."""
    anchor = "\n" + header  # at the start of a line, so "fun X(" does not also match "private fun X("
    if text.count(anchor) != 1:
        raise AnchorMissing(f"{label}: expected 1 occurrence of {header!r}, found {text.count(anchor)}")
    start = text.index(anchor) + len(anchor)
    end = text.find("\n) {\n", start)
    if end < 0:
        raise AnchorMissing(f"{label}: no end of the parameter list after {header!r}")
    params = text[start:end + 1]
    names = PARAM_NAME.findall(params)
    if not names:
        raise AnchorMissing(f"{label}: no parameters found after {header!r}")
    unknown = set(overrides or {}) - set(names)
    if unknown:
        raise AnchorMissing(f"{label}: upstream has no parameter {sorted(unknown)}")
    text = text.replace(anchor, f"\nprivate fun {private_name}(\n")
    call = f"{private_name}(\n" + "".join(
        f"    {n} = {(overrides or {}).get(n, n)},\n" for n in names
    ) + ")"
    return text.rstrip("\n") + f"\n\n{doc}@Composable\n{header}{params}) {{\n{body(call)}}}\n"


def indent(block: str, spaces: int) -> str:
    return "".join((" " * spaces + line) if line.strip() else line for line in block.splitlines(True))


def patch(root: Path, rel: str, transform) -> None:
    path = root / rel
    original = read(path)
    patched = transform(original)
    if patched == original:
        raise AnchorMissing(f"{rel}: no change made (already applied?)")
    write(path, patched)
    print(f"patched {rel}")


OVERLAY_ROLES = {
    # Material and Fenix XML attributes -> theme role; values are written as #AARRGGBB literals.
    "colorSurface": "surface", "colorSurfaceBright": "surface", "colorSurfaceContainer": "surface",
    "colorSurfaceContainerLow": "surface", "colorSurfaceContainerLowest": "surface", "colorSurfaceDim": "surface",
    "colorSurfaceContainerHigh": "surfaceContainerHighest", "colorSurfaceContainerHighest": "surfaceContainerHighest",
    "colorSurfaceVariant": "surfaceContainerHighest", "colorOutlineVariant": "surfaceContainerHighest",
    "colorSurfaceContainerSelected": "surfaceContainerHighest", "layer2": "surfaceContainerHighest",
    "colorOnSurface": "onSurface", "colorOnBackground": "onSurface", "android:textColorPrimary": "onSurface",
    "colorOnSurfaceVariant": "onSurfaceVariant", "android:textColorSecondary": "onSurfaceVariant",
    "android:colorBackground": "surface", "android:windowBackground": "surface",
    "android:statusBarColor": "surface", "android:navigationBarColor": "surface",
    "colorPrimary": "primary", "colorTertiary": "primary", "android:colorAccent": "primary",
    "android:textColorLink": "primary", "colorOnPrimary": "onPrimary", "colorOnTertiary": "onTertiary",
}


FONT_FAMILIES = [
    # Must match KiwiStyleSpec.FONT_FAMILIES (Android's fonts.xml aliases, present on every device).
    "sans-serif", "sans-serif-light", "sans-serif-thin", "sans-serif-medium", "sans-serif-black",
    "sans-serif-condensed", "sans-serif-condensed-light", "sans-serif-smallcaps",
    "serif", "monospace", "serif-monospace", "casual", "cursive",
]


def luminance(hex_color: str) -> float:
    def channel(c: int) -> float:
        v = c / 255
        return v / 12.92 if v <= 0.03928 else ((v + 0.055) / 1.055) ** 2.4
    r, g, b = (int(hex_color[i:i + 2], 16) for i in (1, 3, 5))
    return 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b)


def write_overlays(root: Path) -> None:
    """One <style> per bundled theme and mode, applied at runtime by KiwiThemeManager.applyOverlay.
    Colors are emitted as <color> resources and referenced, because some Fenix attrs only accept references."""
    for mode, folder in (("light", "values"), ("dark", "values-night")):
        colors = []
        styles = []
        for theme_file in sorted((HERE / "theme").glob("*.json")):
            roles = json.loads(read(theme_file)).get(mode) or {}
            slug = "".join(c if c.isalnum() else "_" for c in theme_file.stem).lower()
            styles.append(f'    <style name="KiwiFoxOverlay_{slug}">')
            for role in sorted({r for r in OVERLAY_ROLES.values() if r in roles}):
                colors.append(f'    <color name="kiwifox_{slug}_{role.lower()}">#FF{roles[role][1:].upper()}</color>')
            for attr, role in OVERLAY_ROLES.items():
                if role in roles:
                    styles.append(f'        <item name="{attr}">@color/kiwifox_{slug}_{role.lower()}</item>')
            surface = roles.get("surface")
            if surface:
                light = "true" if luminance(surface) > 0.5 else "false"
                styles.append(f'        <item name="android:windowLightStatusBar">{light}</item>')
                styles.append(f'        <item name="android:windowLightNavigationBar">{light}</item>')
            styles.append("    </style>")
        lines = ['<?xml version="1.0" encoding="utf-8"?>',
                 "<!-- Generated by apply_kiwifox.py from theme/*.json. Do not edit. -->",
                 "<resources>", *colors, *styles, "</resources>"]
        out = root / FENIX / "res" / folder / "kiwifox_overlays.xml"
        write(out, "\n".join(lines) + "\n")
        print(f"wrote   res/{folder}/kiwifox_overlays.xml")
    # One font overlay per Android family (KiwiStyleSpec.FONT_FAMILIES), applied by
    # KiwiThemeManager.applyOverlay so XML screens (Settings) use the style's font too.
    font_styles = []
    for family in FONT_FAMILIES:
        font_styles.append(f'    <style name="KiwiFoxFont_{family.replace("-", "_")}">')
        font_styles.append(f'        <item name="android:fontFamily">{family}</item>')
        font_styles.append("    </style>")
    write(
        root / FENIX / "res/values/kiwifox_fonts.xml",
        "\n".join(['<?xml version="1.0" encoding="utf-8"?>',
                   "<!-- Generated by apply_kiwifox.py. Do not edit. -->",
                   "<resources>", *font_styles, "</resources>"]) + "\n",
    )
    print("wrote   res/values/kiwifox_fonts.xml")
    # The overlays are looked up by name at runtime, so the resource shrinker must not strip them.
    keep = root / FENIX / "res/raw/kiwifox_keep.xml"
    keep.parent.mkdir(parents=True, exist_ok=True)
    write(
        keep,
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<resources xmlns:tools="http://schemas.android.com/tools"\n'
        '    tools:keep="@style/KiwiFoxOverlay_*,@style/KiwiFoxFont_*,@color/kiwifox_*" />\n',
    )
    print("wrote   res/raw/kiwifox_keep.xml")


def copy_sources(root: Path) -> None:
    src = HERE / "kiwifox-src"
    for file in sorted(src.rglob("*")):
        if file.is_file():
            dest = root / file.relative_to(src)
            dest.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(file, dest)
            print(f"added   {file.relative_to(src).as_posix()}")
    assets = root / FENIX / "assets/kiwifox/themes"
    assets.mkdir(parents=True, exist_ok=True)
    for theme in sorted((HERE / "theme").glob("*.json")):
        shutil.copyfile(theme, assets / theme.name)
        print(f"asset   kiwifox/themes/{theme.name}")
        # Header images sit in a folder named after the theme file.
        images = theme.with_suffix("")
        if images.is_dir():
            shutil.copytree(images, assets / images.name, dirs_exist_ok=True)
            print(f"asset   kiwifox/themes/{images.name}/ ({len(list(images.iterdir()))} files)")
    # The code stream live wallpaper (KiwiCodeStream) types KiwiFox's own source.
    code = root / FENIX / "assets/kiwifox/code"
    code.mkdir(parents=True, exist_ok=True)
    kiwi_src = src / "mobile/android/fenix/app/src/main/java/org/mozilla/fenix/kiwifox"
    for name in CODE_STREAM_FILES:
        shutil.copyfile(kiwi_src / name, code / (name + ".txt"))
    print(f"asset   kiwifox/code/ ({len(CODE_STREAM_FILES)} files)")


# KiwiFox sources the code stream live wallpaper types out.
CODE_STREAM_FILES = ["VsCodeTheme.kt", "ThemeConverter.kt", "KiwiTheme.kt", "CssThemeExtractor.kt", "KiwiCodeStream.kt"]


def patch_firefox_theme(text: str) -> str:
    text = insert_after(
        text,
        "import androidx.compose.runtime.ReadOnlyComposable\n",
        "import androidx.compose.ui.platform.LocalContext\n",
        "FirefoxTheme imports",
    )
    text = insert_after(
        text,
        "import mozilla.components.compose.base.theme.privateColorPalette\n",
        "import mozilla.components.compose.base.utils.inComposePreview\n"
        "import org.mozilla.fenix.kiwifox.KiwiThemeManager\n",
        "FirefoxTheme imports 2",
    )
    text = insert_after(
        text,
        "            Theme.Private -> acornPrivateColorScheme()\n        }\n",
        "\n"
        "    // KiwiFox: the selected theme overrides the Material roles for light and dark mode.\n"
        "    val kiwiTheme = if (inComposePreview) {\n"
        "        null\n"
        "    } else {\n"
        "        KiwiThemeManager.ensureLoaded(LocalContext.current)\n"
        "        KiwiThemeManager.current\n"
        "    }\n"
        "    val themedColorScheme: ColorScheme =\n"
        "        when {\n"
        "            kiwiTheme == null -> colorScheme\n"
        "            theme == Theme.Light -> kiwiTheme.apply(colorScheme, darkMode = false)\n"
        "            theme == Theme.Dark || theme == Theme.Oled -> kiwiTheme.apply(colorScheme, darkMode = true)\n"
        "            else -> colorScheme\n"
        "        }\n",
        "FirefoxTheme colorScheme",
    )
    return replace_once(
        text,
        "            colorScheme = colorScheme,\n",
        "            colorScheme = themedColorScheme,\n",
        "FirefoxTheme AcornTheme call",
    )


def patch_customization_fragment(text: str) -> str:
    text = insert_after(
        text,
        "import androidx.navigation.fragment.navArgs\n",
        "import androidx.navigation.fragment.findNavController\n",
        "CustomizationFragment imports",
    )
    text = insert_after(
        text,
        "import org.mozilla.fenix.ext.components\n",
        "import org.mozilla.fenix.ext.getPreferenceKey\n",
        "CustomizationFragment imports 2",
    )
    return insert_after(
        text,
        "        setPreferencesFromResource(R.xml.customization_preferences, rootKey)\n",
        "\n"
        "        // KiwiFox theme picker.\n"
        "        findPreference<Preference>(getPreferenceKey(R.string.pref_key_kiwifox_themes))?.setOnPreferenceClickListener {\n"
        "            findNavController().navigate(R.id.kiwiThemesFragment)\n"
        "            true\n"
        "        }\n",
        "CustomizationFragment onCreatePreferences",
    )


def patch_customization_xml(text: str) -> str:
    return insert_after(
        text,
        '        android:title="@string/preferences_theme"\n        app:iconSpaceReserved="false">\n',
        "        <androidx.preference.Preference\n"
        '            android:key="@string/pref_key_kiwifox_themes"\n'
        '            android:title="@string/kiwifox_themes_title"\n'
        '            android:summary="@string/kiwifox_themes_summary"\n'
        '            app:iconSpaceReserved="false" />\n\n',
        "customization_preferences.xml theme category",
    )


def patch_nav_graph(text: str) -> str:
    return insert_before(
        text,
        '    <fragment\n        android:id="@+id/wallpaperSettingsFragment"\n',
        "    <fragment\n"
        '        android:id="@+id/kiwiThemesFragment"\n'
        '        android:name="org.mozilla.fenix.kiwifox.KiwiThemesFragment"\n'
        '        android:label="@string/kiwifox_themes_title" />\n',
        "nav_graph.xml",
    )


def patch_strings(text: str) -> str:
    return insert_after(
        text,
        '    <string name="preferences_customize">Customize</string>\n',
        "\n"
        "    <!-- KiwiFox: title of the theme picker screen and its entry in Customize settings -->\n"
        '    <string name="kiwifox_themes_title">Toolbar themes</string>\n'
        "    <!-- KiwiFox: summary under the Customize entry -->\n"
        '    <string name="kiwifox_themes_summary">Pick a theme or import one from a link or file</string>\n'
        "    <!-- KiwiFox: the row that restores Firefox\\'s own colors -->\n"
        '    <string name="kiwifox_theme_default">Firefox default</string>\n'
        '    <string name="kiwifox_theme_default_summary">No theme applied</string>\n'
        "    <!-- KiwiFox: subtitle of a theme shipped with the app -->\n"
        '    <string name="kiwifox_theme_bundled">Bundled</string>\n'
        "    <!-- KiwiFox: import buttons and dialog -->\n"
        '    <string name="kiwifox_import_link">Import from link</string>\n'
        '    <string name="kiwifox_import_file">Import file</string>\n'
        '    <string name="kiwifox_import_action">Import</string>\n'
        '    <string name="kiwifox_cancel">Cancel</string>\n'
        '    <string name="kiwifox_import_hint">Links: addons.mozilla.org themes, GitHub repos, open-vsx.org or VS Code Marketplace themes, or direct .xpi/.zip/.css/.json/.vsix. Files: theme .xpi/.zip, manifest.json, userChrome.css, VS Code .vsix or color theme .json.</string>\n'
        "    <!-- KiwiFox: section headers of the theme list -->\n"
        '    <string name="kiwifox_section_installed">Installed</string>\n'
        '    <string name="kiwifox_section_catalog">r/FirefoxCSS themes</string>\n'
        '    <string name="kiwifox_catalog_summary">The most popular userChrome.css themes, fetched from their GitHub repositories. Only themes whose toolbar colors are literal values convert; others take their colors from an AMO theme or browser state, and Add explains why.</string>\n'
        "    <!-- KiwiFox: catalogue row actions -->\n"
        '    <string name="kiwifox_add">Add</string>\n'
        '    <string name="kiwifox_installed">Installed</string>\n'
        "    <!-- KiwiFox: Customize > Toolbar switch for the Kiwi-style Home button -->\n"
        '    <string name="kiwifox_home_button">Home button</string>\n'
        '    <string name="kiwifox_home_button_summary">Show a Home button at the start of the toolbar, like Kiwi Browser</string>\n'
        "    <!-- KiwiFox: Settings section titles, mirroring Kiwi Browser -->\n"
        '    <string name="kiwifox_category_basics">Basics</string>\n'
        '    <string name="kiwifox_category_autofill">Autofill</string>\n'
        '    <string name="kiwifox_category_appearance">Appearance</string>\n'
        '    <string name="kiwifox_category_more">More</string>\n'
        "    <!-- KiwiFox: import status messages. %1$s is the theme name or the error -->\n"
        '    <string name="kiwifox_import_working">Importing…</string>\n'
        '    <string name="kiwifox_import_done">Imported and applied: %1$s</string>\n'
        '    <string name="kiwifox_import_failed">Import failed: %1$s</string>\n',
        "strings.xml",
    )


def patch_preference_keys(text: str) -> str:
    return insert_after(
        text,
        '    <string name="pref_key_light_theme" translatable="false">pref_key_light_theme</string>\n',
        '    <string name="pref_key_kiwifox_themes" translatable="false">pref_key_kiwifox_themes</string>\n'
        '    <string name="pref_key_kiwifox_home_button" translatable="false">pref_key_kiwifox_home_button</string>\n',
        "preference_keys.xml",
    )


def patch_import_flags_nimbus(text: str) -> str:
    """Bookmark import from file is a hidden feature in release Firefox; KiwiFox ships it on."""
    return replace_once(
        text,
        "        description: If true, the import bookmarks feature will be enabled.\n        default: false\n",
        "        description: If true, the import bookmarks feature will be enabled.\n        default: true\n",
        "nimbus.fml.yaml import-bookmarks",
    )


def patch_import_flags_settings(text: str) -> str:
    """Password import from file (CSV) likewise."""
    return replace_once(
        text,
        "            key = appContext.getPreferenceKey(R.string.pref_key_enable_import_passwords),\n            default = false,\n",
        "            key = appContext.getPreferenceKey(R.string.pref_key_enable_import_passwords),\n            default = true,\n",
        "Settings.kt importPasswordsFeatureFlagEnabled",
    )


def patch_home_activity(text: str) -> str:
    """Apply the bundled theme overlay before views inflate; tint the XML app bar and system bars."""
    text = insert_after(
        text,
        "            themeManager.setActivityTheme(this)\n",
        "            KiwiThemeManager.applyOverlay(this)\n",
        "HomeActivity setupTheme",
    )
    text = insert_after(
        text,
        "import org.mozilla.fenix.theme.ThemeManager\n",
        "import org.mozilla.fenix.kiwifox.KiwiThemeManager\n",
        "HomeActivity imports",
    )
    text = insert_after(
        text,
        "            isToolbarInflated = true\n",
        "            KiwiThemeManager.applyToActivity(this)\n",
        "HomeActivity toolbar inflate",
    )
    return insert_after(
        text,
        "    override fun onResume() {\n        super.onResume()\n",
        "        KiwiThemeManager.applyToActivity(this)\n",
        "HomeActivity onResume",
    )


def patch_home_activity_windows(text: str) -> str:
    """Dialogs, bottom sheets, menus and popups get their window manager from the activity: hand out
    KiwiWindows' wrapper so KiwiViewTint sees (and themes) each window as it is added."""
    return replace_once(
        text,
        "            return inflater\n        }\n        return super.getSystemService(name)\n    }\n",
        "            return inflater\n        }\n"
        "        if (WINDOW_SERVICE == name) return org.mozilla.fenix.kiwifox.KiwiWindows.wrap(super.getSystemService(name))\n"
        "        return super.getSystemService(name)\n    }\n",
        "HomeActivity getSystemService",
    )


def patch_home_button_settings(text: str) -> str:
    """Kiwi Browser shows a Home button at the start of the toolbar; KiwiFox does too, switchable."""
    return insert_after(
        text,
        "            default = { ShortcutType.NEW_TAB.value },\n            persistDefaultIfNotExists = true,\n        )\n",
        "\n"
        "    /** KiwiFox: show a Home button at the start of the toolbar, as Kiwi Browser does. */\n"
        "    var kiwiHomeButton by\n"
        "        booleanPreference(\n"
        "            key = appContext.getPreferenceKey(R.string.pref_key_kiwifox_home_button),\n"
        "            default = true,\n"
        "        )\n",
        "Settings.kt kiwiHomeButton",
    )


def patch_toolbar_middleware(text: str) -> str:
    return insert_after(
        text,
        "        return listOf(\n                ToolbarActionConfig(ToolbarAction.Back) { isWideScreen },\n",
        "                ToolbarActionConfig(ToolbarAction.Homepage) { settings.kiwiHomeButton },\n",
        "BrowserToolbarMiddleware start actions",
    )


def patch_customization_toolbar_xml(text: str) -> str:
    return insert_after(
        text,
        '            android:key="@string/pref_key_toolbar_bottom"\n            android:title="@string/preference_bottom_toolbar" />\n',
        "        <androidx.preference.SwitchPreferenceCompat\n"
        '            android:defaultValue="true"\n'
        '            android:key="@string/pref_key_kiwifox_home_button"\n'
        '            android:title="@string/kiwifox_home_button"\n'
        '            android:summary="@string/kiwifox_home_button_summary"\n'
        '            app:iconSpaceReserved="false" />\n',
        "customization_preferences.xml toolbar category",
    )


AC_COMPOSE = "mobile/android/android-components/components/compose"
AC_TOOLBAR = f"{AC_COMPOSE}/browser-toolbar/src/main/java/mozilla/components/compose/browser/toolbar"
KIWI_STYLE_IMPORTS = (
    "import mozilla.components.compose.base.theme.KiwiStyles\n"
    "import mozilla.components.compose.base.theme.kiwiFieldBorder\n"
)


def patch_acorn_theme(text: str) -> str:
    """Material shapes and typography, AcornTheme.typography and the default text color follow the KiwiFox theme."""
    text = replace_once(
        text,
        "            shapes = AcornShapes,\n",
        "            shapes = KiwiStyles.shapes ?: AcornShapes,\n"
        "            typography = KiwiStyles.materialTypography ?: MaterialTheme.typography,\n",
        "AcornTheme shapes",
    )
    # Text with no color of its own takes LocalContentColor, which is black outside a Surface: on a
    # dark theme page (KiwiFox's Menu and Wallpaper settings) that was black on dark. The page's text color.
    text = replace_once(
        text,
        "                LocalTextSelectionColors provides textSelectionColors,\n",
        "                LocalTextSelectionColors provides textSelectionColors,\n"
        "                androidx.compose.material3.LocalContentColor provides colorScheme.onBackground,\n",
        "AcornTheme content color",
    )
    return replace_once(
        text,
        "        get() = defaultTypography\n",
        "        get() = KiwiStyles.typography ?: defaultTypography\n",
        "AcornTheme.typography",
    )


def patch_full_display_toolbar(text: str) -> str:
    """Address field: theme radius, height (inside the fixed 48 dp slot) and border."""
    text = insert_after(text, "import mozilla.components.compose.base.theme.AcornTheme\n", KIWI_STYLE_IMPORTS,
                        "FullDisplayToolbar imports")
    return replace_once(
        text,
        "                            .height(48.dp)\n"
        "                            .background(\n"
        "                                color = MaterialTheme.colorScheme.surfaceContainerHighest,\n"
        "                                shape = CircleShape,\n"
        "                            )\n",
        "                            .height(48.dp)\n"
        "                            .padding(vertical = KiwiStyles.fieldInset)\n"
        "                            .kiwiFieldBorder(focused = false)\n"
        "                            .background(\n"
        "                                color = MaterialTheme.colorScheme.surfaceContainerHighest,\n"
        "                                shape = KiwiStyles.fieldShape,\n"
        "                            )\n",
        "FullDisplayToolbar field",
    )


def patch_edit_toolbar(text: str) -> str:
    text = insert_after(text, "import mozilla.components.compose.base.theme.AcornTheme\n", KIWI_STYLE_IMPORTS,
                        "BrowserEditToolbar imports")
    return replace_once(
        text,
        "                        .height(48.dp)\n"
        "                        .clip(shape = CircleShape)\n",
        "                        .height(48.dp)\n"
        "                        .padding(vertical = KiwiStyles.fieldInset)\n"
        "                        .kiwiFieldBorder(focused = true)\n"
        "                        .clip(shape = KiwiStyles.fieldShape)\n",
        "BrowserEditToolbar field",
    )


def patch_origin(text: str) -> str:
    """The page title line builds its TextStyle inline, so it needs the theme font explicitly."""
    text = insert_after(text, "import mozilla.components.compose.base.theme.AcornTheme\n",
                        "import mozilla.components.compose.base.theme.KiwiStyles\n", "Origin imports")
    return replace_once(
        text,
        "        style =\n"
        "            TextStyle(\n"
        "                fontSize = URL_TEXT_SIZE_ALONE.sp,\n"
        "                color = MaterialTheme.colorScheme.onSurface,\n"
        "            ),\n",
        "        style =\n"
        "            KiwiStyles.font(\n"
        "                TextStyle(\n"
        "                    fontSize = URL_TEXT_SIZE_ALONE.sp,\n"
        "                    color = MaterialTheme.colorScheme.onSurface,\n"
        "                ),\n"
        "            ),\n",
        "Origin title style",
    )


def patch_inline_autocomplete(text: str) -> str:
    text = insert_after(text, "import mozilla.components.compose.base.theme.AcornTheme\n",
                        "import mozilla.components.compose.base.theme.KiwiStyles\n", "InlineAutocompleteTextField imports")
    return replace_once(
        text,
        "                    TextStyle(\n"
        "                        fontSize = TEXT_SIZE.sp,\n"
        "                        color = MaterialTheme.colorScheme.onSurface,\n",
        "                    TextStyle(\n"
        "                        fontFamily = KiwiStyles.current.fontFamily,\n"
        "                        fontSize = TEXT_SIZE.sp,\n"
        "                        color = MaterialTheme.colorScheme.onSurface,\n",
        "InlineAutocompleteTextField text style",
    )


def patch_home_activity_scale(text: str) -> str:
    """Text and interface scale from the theme style apply to the whole activity configuration."""
    return replace_once(
        text,
        "        base.components.strictMode.allowViolation(StrictMode::allowThreadDiskReads) {\n"
        "            super.attachBaseContext(base)\n",
        "        base.components.strictMode.allowViolation(StrictMode::allowThreadDiskReads) {\n"
        "            super.attachBaseContext(KiwiThemeManager.wrapBaseContext(base))\n",
        "HomeActivity attachBaseContext",
    )


def patch_style_strings(text: str) -> str:
    return insert_after(
        text,
        '    <string name="kiwifox_import_failed">Import failed: %1$s</string>\n',
        "    <!-- KiwiFox: Style section of the theme screen. %1$s is the theme name -->\n"
        '    <string name="kiwifox_style_title">Style: %1$s</string>\n'
        '    <string name="kiwifox_style_stock">Firefox\\\'s own shapes, font and sizes</string>\n'
        '    <string name="kiwifox_theme_styled">styled</string>\n'
        '    <string name="kiwifox_style_pill">Round address bar</string>\n'
        '    <string name="kiwifox_style_home_wallpaper">Image themes: artwork behind the homepage</string>\n'
        '    <string name="kiwifox_style_field_radius">Address bar corners</string>\n'
        '    <string name="kiwifox_style_field_height">Address bar height</string>\n'
        '    <string name="kiwifox_style_field_border">Address bar border</string>\n'
        '    <string name="kiwifox_style_corners">Corner radius (menus, cards, dialogs)</string>\n'
        '    <string name="kiwifox_style_text_scale">Text size</string>\n'
        '    <string name="kiwifox_style_ui_scale">Interface scale</string>\n'
        '    <string name="kiwifox_style_font">Font</string>\n'
        '    <string name="kiwifox_style_font_system">System font</string>\n'
        '    <string name="kiwifox_style_font_theme">Theme\\\'s font</string>\n'
        '    <string name="kiwifox_style_font_choose">Choose</string>\n'
        '    <string name="kiwifox_style_font_import">Import .ttf</string>\n'
        '    <string name="kiwifox_style_reset">Reset to theme</string>\n'
        '    <string name="kiwifox_style_hint">Imported userChrome.css themes fill these in from the theme\\\'s CSS and user.js. Changes apply to the selected theme; text size, interface scale and font reload the screen.</string>\n',
        "strings.xml style",
    )


def patch_amo_catalog_strings(text: str) -> str:
    return insert_before(
        text,
        '    <string name="kiwifox_catalog_summary">',
        "    <!-- KiwiFox: section of popular addons.mozilla.org themes on the theme screen -->\n"
        '    <string name="kiwifox_section_amo">Popular Firefox themes</string>\n'
        '    <string name="kiwifox_amo_summary">The most-used themes on addons.mozilla.org that convert completely: colors only, no images, readable address bar, and each one looks different.</string>\n'
        "    <!-- KiwiFox: section of VS Code color themes on the theme screen -->\n"
        '    <string name="kiwifox_section_vscode">VS Code themes</string>\n'
        '    <string name="kiwifox_vscode_summary">Popular code editor themes, downloaded from Open VSX. The editor colors become the toolbar and homepage, and the accent color of the theme colors the icons. Themes with a light version use it in light mode.</string>\n',
        "strings.xml amo catalogue",
    )


KIWI_GROUPS = [
    # (category title string, [preference keys in order]) mirroring Kiwi Browser's Settings sections.
    ("kiwifox_category_basics", ["pref_key_search_settings", "pref_key_home", "pref_key_make_default_browser"]),
    ("kiwifox_category_autofill", ["pref_key_credit_cards", "pref_key_passwords", "pref_key_email_masks"]),
    ("kiwifox_category_appearance", ["pref_key_accessibility", "pref_key_tabs", "pref_key_customize", "pref_key_language"]),
]


def patch_settings_groups(text: str) -> str:
    """Split the General category into Kiwi's Basics / Autofill / Appearance; leftovers go to More."""
    start_anchor = '    <androidx.preference.PreferenceCategory\n        android:title="@string/preferences_category_general"'
    end_anchor = "    </androidx.preference.PreferenceCategory>\n"
    if text.count(start_anchor) != 1:
        raise AnchorMissing(f"preferences.xml: expected 1 General category, found {text.count(start_anchor)}")
    start = text.index(start_anchor)
    end = text.index(end_anchor, start) + len(end_anchor)
    block = text[start:end]
    header_end = block.index(">", len(start_anchor)) + 1
    header_attrs = block[len("    <androidx.preference.PreferenceCategory"):header_end - 1]
    body = block[header_end:block.rindex(end_anchor)]
    elements = re.findall(r"\s*<[A-Za-z0-9_.]+(?:\s[^>]*?)?/>", body, flags=re.S)
    if "".join(elements).strip() != body.strip():
        raise AnchorMissing("preferences.xml: General category has nested or unexpected elements")
    by_key = {}
    order = []
    for element in elements:
        m = re.search(r'android:key="@string/([A-Za-z0-9_]+)"', element)
        key = m.group(1) if m else f"_anon{len(order)}"
        by_key[key] = element.strip("\n")
        order.append(key)
    used = set()
    out = []
    attrs_wo_title = re.sub(r'\s*android:title="[^"]*"', "", header_attrs)
    def category(title_key, keys):
        items = [by_key[k] for k in keys if k in by_key]
        if not items:
            return
        used.update(k for k in keys if k in by_key)
        out.append('    <androidx.preference.PreferenceCategory\n        android:title="@string/' + title_key + '"' + attrs_wo_title + ">\n")
        out.extend(item + "\n" for item in items)
        out.append(end_anchor + "\n")
    for title_key, keys in KIWI_GROUPS:
        category(title_key, keys)
    category("kiwifox_category_more", [k for k in order if k not in used])
    return text[:start] + "".join(out).rstrip("\n") + "\n" + text[end:]


def patch_app_identity(text: str, app: dict) -> str:
    start_anchor, end_anchor = "release releaseTemplate >> {", "benchmark releaseTemplate >> {"
    for anchor in (start_anchor, end_anchor):
        if text.count(anchor) != 1:
            raise AnchorMissing(f"build.gradle: expected 1 occurrence of {anchor!r}, found {text.count(anchor)}")
    start = text.index(start_anchor)
    end = text.index(end_anchor, start)
    block = text[start:end]
    for old, new in (
        ('applicationIdSuffix ".firefox"', f'applicationIdSuffix "{app["applicationIdSuffix"]}"'),
        ('"sharedUserId": "org.mozilla.firefox.sharedID"', f'"sharedUserId": "{app["sharedUserId"]}"'),
    ):
        if block.count(old) != 1:
            raise AnchorMissing(f"build.gradle release block: expected 1 occurrence of {old!r}, found {block.count(old)}")
        block = block.replace(old, new)
    return text[:start] + block + text[end:]


KIWI_SURFACES = "org.mozilla.fenix.kiwifox.KiwiSurfaces"


def patch_firefox_theme_mode(text: str) -> str:
    """Tell the tree whether a KiwiFox theme applies and in which mode (null in private mode)."""
    text = insert_after(
        text,
        "            theme == Theme.Dark || theme == Theme.Oled -> kiwiTheme.apply(colorScheme, darkMode = true)\n"
        "            else -> colorScheme\n"
        "        }\n",
        "    val kiwiDark: Boolean? =\n"
        "        when {\n"
        "            kiwiTheme == null -> null\n"
        "            theme == Theme.Light -> false\n"
        "            theme == Theme.Dark || theme == Theme.Oled -> true\n"
        "            else -> null\n"
        "        }\n",
        "FirefoxTheme kiwiDark",
    )
    return replace_once(
        text,
        "            gradients = gradients,\n            content = content,\n",
        f"            gradients = gradients,\n            content = {{ {KIWI_SURFACES}.ProvideMode(kiwiDark, content) }},\n",
        "FirefoxTheme content",
    )


def patch_home_fragment_background(text: str) -> str:
    """Desktop `ntp_background` behind the homepage (a user wallpaper still draws on top, as on desktop)."""
    # Firefox 159 passes WallpaperBackground( its arguments on the next lines, 160+ calls a one-line helper.
    # The user's own photo (KiwiWallpaper) replaces Firefox's wallpaper, whose 162 default is an opaque gradient.
    text = replace_once(
        text,
        "                        if (!isPrivateMode) {\n                            WallpaperBackground(",
        f"                        if (!isPrivateMode) {KIWI_SURFACES}.HomeBackground()\n"
        f"                        if (!isPrivateMode && !{KIWI_SURFACES}.hidesFirefoxWallpaper()) {{\n"
        "                            WallpaperBackground(",
        "HomeFragment wallpaper",
    )
    # Fenix sets the system bars from its own theme on every homepage show; put KiwiFox's back.
    return insert_after(
        text,
        "            activity.themeManager.applyStatusBarTheme(activity)\n",
        "            org.mozilla.fenix.kiwifox.KiwiThemeManager.reapplySystemBarIcons(activity)\n",
        "HomeFragment system bars",
    )


def patch_homepage_header(text: str) -> str:
    """Homepage options (Homepage wallpaper screen): hide the logo and wordmark; move the private button."""
    text = replace_once(
        text,
        "                PrivateBrowsingButton(\n                    color = privateBrowsingButtonColor,\n",
        "                if (!org.mozilla.fenix.kiwifox.KiwiWallpaper.privateButtonInToolbar(LocalContext.current)) PrivateBrowsingButton(\n"
        "                    color = privateBrowsingButtonColor,\n",
        "HomepageHeader private button",
    )
    return replace_once(
        text,
        "        if (!browsingMode.isPrivate) {\n            WordmarkAndLogo(",
        "        if (!browsingMode.isPrivate && !org.mozilla.fenix.kiwifox.KiwiWallpaper.logoHidden(LocalContext.current)) {\n"
        "            WordmarkAndLogo(",
        "HomepageHeader wordmark",
    )


def patch_home_toolbar_private(text: str) -> str:
    """The private browsing button in the homepage's top bar when the user moves it there."""
    return replace_once(
        text,
        "                HomeToolbarActionConfig(HomeToolbarAction.PrivateMode) {\n"
        "                    settings.isHomepageMiddleSearchEnabled\n",
        "                HomeToolbarActionConfig(HomeToolbarAction.PrivateMode) {\n"
        "                    settings.isHomepageMiddleSearchEnabled ||\n"
        "                        org.mozilla.fenix.kiwifox.KiwiWallpaper.privateButtonInToolbar(uiContext)\n",
        "home BrowserToolbarMiddleware private mode action",
    )


def patch_homepage_scope(text: str) -> str:
    """The homepage content in the new tab page colors: keep the original under a new name, wrap it."""
    return wrap_function(
        text,
        "internal fun Homepage(\n",
        "KiwiUnthemedHomepage",
        "Homepage",
        lambda call: f"    {KIWI_SURFACES}.HomeScope {{\n{indent(call, 8)}\n    }}\n",
        "/** KiwiFox: the homepage in the theme's new tab page colors (desktop `ntp_*`). */\n",
    )


def patch_menu_sheet_scope(text: str) -> str:
    """The main menu sheet in the theme's popup colors."""
    return wrap_function(
        text,
        "fun MenuDialogBottomSheet(\n",
        "KiwiUnthemedMenuDialogBottomSheet",
        "MenuDialogBottomSheet",
        lambda call: f"    {KIWI_SURFACES}.PopupScope {{\n{indent(call, 8)}\n    }}\n",
        "/** KiwiFox: the menu sheet in the theme's popup colors (desktop `popup*`). */\n",
    )


def patch_awesomebar_scope(text: str) -> str:
    """Search suggestions (desktop's address bar dropdown) in the theme's popup colors."""
    text = replace_once(
        text,
        "modifier.background(MaterialTheme.colorScheme.surface).fillMaxSize().pointerInput(\n"
        "                            WindowInsets.isImeVisible\n",
        f"modifier.background({KIWI_SURFACES}.popupBackground(MaterialTheme.colorScheme.surface)).fillMaxSize().pointerInput(\n"
        "                            WindowInsets.isImeVisible\n",
        "AwesomeBar background",
    )
    text = replace_once(
        text,
        "                        AwesomeBar(\n                            text = state.query,\n",
        f"                        {KIWI_SURFACES}.PopupScope {{\n"
        "                        AwesomeBar(\n                            text = state.query,\n",
        "AwesomeBar scope open",
    )
    return replace_once(
        text,
        "                            profiler = components.core.engine.profiler,\n                        )\n",
        "                            profiler = components.core.engine.profiler,\n                        )\n"
        "                        }\n",
        "AwesomeBar scope close",
    )


def patch_browser_toolbar_header(text: str) -> str:
    """Header images and translucent toolbar color behind the toolbar; theme icon color for toolbar buttons."""
    text = insert_after(
        text,
        "import mozilla.components.compose.base.theme.AcornTheme\n",
        "import mozilla.components.compose.base.theme.KiwiHeaderBox\n"
        "import mozilla.components.compose.base.theme.KiwiStyles\n",
        "BrowserToolbar imports",
    )
    text = replace_once(
        text,
        "    val backgroundColor = MaterialTheme.colorScheme.surface\n",
        "    val backgroundColor = KiwiStyles.toolbarColor(MaterialTheme.colorScheme.surface)\n",
        "BrowserToolbar background",
    )
    text = replace_once(
        text,
        "                } else {\n                    MaterialTheme.colorScheme.surface\n                },\n",
        "                } else {\n                    KiwiStyles.toolbarColor(MaterialTheme.colorScheme.surface)\n                },\n",
        "BrowserToolbar edit background",
    )
    return wrap_function(
        text,
        "fun BrowserToolbar(\n",
        "KiwiUnthemedBrowserToolbar",
        "BrowserToolbar",
        lambda call: f"    KiwiHeaderBox {{\n{indent(call, 8)}\n    }}\n",
        "/**\n"
        " * KiwiFox: [KiwiUnthemedBrowserToolbar] over the theme's header (frame color and images), with the\n"
        " * theme's `icons` color on the browser actions unless the caller sets one.\n"
        " */\n",
        overrides={"browserActionsColor": "browserActionsColor ?: KiwiStyles.iconColor()"},
    )


def patch_action_container_icons(text: str) -> str:
    """Toolbar buttons take a theme's own icon (KiwiIcons, from userChrome.css) before Firefox's."""
    return replace_once(
        text,
        "    return remember(this, context, tint) {\n"
        "        AppCompatResources.getDrawable(context, drawableResId)?.apply { mutate().setTint(tint.toArgb()) }\n",
        "    val kiwiIcons = mozilla.components.compose.base.theme.KiwiIcons.version\n"
        "    return remember(this, context, tint, kiwiIcons) {\n"
        "        (\n"
        "            mozilla.components.compose.base.theme.KiwiIcons.drawable(context, drawableResId)\n"
        "                ?: AppCompatResources.getDrawable(context, drawableResId)\n"
        "        )?.apply { mutate().setTint(tint.toArgb()) }\n",
        "ActionContainer icon",
    )


def patch_browser_actions_attention(text: str) -> str:
    """Desktop `icons_attention` (active toolbar buttons) on the browser actions."""
    return replace_once(
        text,
        "            colorScheme = MaterialTheme.colorScheme.copy(onSurface = color),\n",
        "            colorScheme = MaterialTheme.colorScheme.copy(\n"
        "                onSurface = color,\n"
        "                tertiary = KiwiStyles.chrome()?.iconsAttention?.takeIf { it != Color.Unspecified }\n"
        "                    ?: MaterialTheme.colorScheme.tertiary,\n"
        "            ),\n",
        "FullDisplayToolbar icons_attention",
    )


def patch_edit_toolbar_focus_field(text: str) -> str:
    """Desktop `toolbar_field_focus`: the address field background while editing."""
    return replace_once(
        text,
        "                        .background(color = MaterialTheme.colorScheme.surfaceContainerHighest),\n",
        "                        .background(color = KiwiStyles.fieldFocus(MaterialTheme.colorScheme.surfaceContainerHighest)),\n",
        "BrowserEditToolbar focus field",
    )


def patch_inline_autocomplete_focus_text(text: str) -> str:
    """Desktop `toolbar_field_text_focus`: the address text while editing."""
    return replace_once(
        text,
        "                        fontFamily = KiwiStyles.current.fontFamily,\n"
        "                        fontSize = TEXT_SIZE.sp,\n"
        "                        color = MaterialTheme.colorScheme.onSurface,\n",
        "                        fontFamily = KiwiStyles.current.fontFamily,\n"
        "                        fontSize = TEXT_SIZE.sp,\n"
        "                        color = KiwiStyles.fieldTextFocus(MaterialTheme.colorScheme.onSurface),\n",
        "InlineAutocompleteTextField focus text",
    )


def patch_display_field_over_header(text: str) -> str:
    """Desktop `toolbar_field` keeps its alpha over the header: the artwork shows through the address field."""
    return replace_once(
        text,
        "                                color = MaterialTheme.colorScheme.surfaceContainerHighest,\n"
        "                                shape = KiwiStyles.fieldShape,\n",
        "                                color = KiwiStyles.fieldColor(MaterialTheme.colorScheme.surfaceContainerHighest),\n"
        "                                shape = KiwiStyles.fieldShape,\n",
        "FullDisplayToolbar field over header",
    )


def patch_amo_image_strings(text: str) -> str:
    return insert_before(
        text,
        '    <string name="kiwifox_section_amo">',
        "    <!-- KiwiFox: section of popular image / animated addons.mozilla.org themes on the theme screen -->\n"
        '    <string name="kiwifox_section_amo_images">Popular image themes</string>\n'
        '    <string name="kiwifox_amo_images_summary">The most-used themes on addons.mozilla.org whose look is artwork, including animated ones. The artwork runs across the status bar and toolbar, as it runs across the tab strip and toolbar on desktop.</string>\n',
        "strings.xml amo image catalogue",
    )


def patch_tabs_tray_scope(text: str) -> str:
    """The tab tray in desktop's tab strip colors (tab_selected, tab_text, tab_background_text, tab_line)."""
    return replace_once(
        text,
        "        trackersBlockedCount: Int?,\n    ) {\n        val tabGroupDotColors = tabGroupDotColors()\n        TabsTray(\n",
        f"        trackersBlockedCount: Int?,\n    ) = {KIWI_SURFACES}.TabsScope {{\n"
        "        val tabGroupDotColors = tabGroupDotColors()\n        TabsTray(\n",
        "TabManagementFragment RenderTabsTray",
    )


def patch_tab_outline(text: str) -> str:
    """The selected tab's outline in the theme's accent, not Firefox's purple gradient."""
    return replace_once(
        text,
        "brush = FirefoxTheme.gradients.tabOutline.brush)",
        f"brush = {KIWI_SURFACES}.tabOutline(FirefoxTheme.gradients.tabOutline.brush))",
        "SharedTabItemUi tabItemBorderFocused",
    )


def patch_tabs_tray_system_bars(text: str) -> str:
    """The tab tray sets the system bar icons from its own colors (setStatusBarTheme, a luminance rule); KiwiFox's
    painted bars stay on top of it, so put back the icons KiwiFox chose for them."""
    return insert_after(
        text,
        "                    window?.setNavigationBarTheme(navigationBarColor.toArgb())\n",
        "                    activity?.let { org.mozilla.fenix.kiwifox.KiwiThemeManager.applySystemBarIcons(it) }\n",
        "TabManagementFragment system bars",
    )


def patch_menu_fragment_items(text: str) -> str:
    """Firefox 162+: the menu without the items turned off in Settings > Customize > Menu (KiwiMenu.filter)."""
    return replace_once(
        text,
        "            configuration = buildMenuConfigurationFor(args.accessPoint),\n",
        "            configuration = org.mozilla.fenix.kiwifox.KiwiMenu.filter(\n"
        "                requireContext(),\n"
        "                buildMenuConfigurationFor(args.accessPoint),\n"
        "            ),\n",
        "MenuFragment buildMenuItemsRegistry",
    )


def patch_menu_fragment_size(text: str) -> str:
    """Firefox 162+: the menu body at the size chosen in Settings > Customize > Menu (KiwiMenu.MenuSize)."""
    call = (
        "                    Menu(\n"
        "                        store = menuStore,\n"
        "                        modifier = Modifier.testTag(MenuTestTag.MAIN_MENU),\n"
        "                        onHeaderDarkBackgroundChanged = { isHeaderDark = it },\n"
        "                    )\n"
    )
    wrapped = "                    org.mozilla.fenix.kiwifox.KiwiMenu.MenuSize {\n" + "".join(
        "    " + line + "\n" for line in call.rstrip("\n").split("\n")
    ) + "                    }\n"
    return replace_once(text, call, wrapped, "MenuFragment Menu size")


def patch_customization_menu_xml(text: str) -> str:
    """A "Menu" entry under Toolbar themes in Settings > Customize, wired up by KiwiMenu.bindPreference."""
    anchor = 'android:key="@string/pref_key_kiwifox_themes"'
    if text.count(anchor) != 1:
        raise AnchorMissing(f"customization_preferences.xml: expected 1 occurrence of {anchor!r}, found {text.count(anchor)}")
    end = text.index("/>\n", text.index(anchor)) + len("/>\n")
    entry = (
        "        <!-- KiwiFox: the main menu's items and size (KiwiMenu) -->\n"
        "        <androidx.preference.Preference\n"
        '            android:key="kiwifox_menu"\n'
        '            android:title="Menu"\n'
        '            android:summary="Choose the items in the main menu and how compact it is"\n'
        '            app:iconSpaceReserved="false" />\n\n'
    )
    return text[:end] + "\n" + entry + text[end:].lstrip("\n")


def patch_nav_graph_menu(text: str) -> str:
    return insert_before(
        text,
        '    <fragment\n        android:id="@+id/kiwiThemesFragment"\n',
        "    <fragment\n"
        '        android:id="@+id/kiwiMenuFragment"\n'
        '        android:name="org.mozilla.fenix.kiwifox.KiwiMenuFragment"\n'
        '        android:label="Menu" />\n',
        "nav_graph.xml menu",
    )


def patch_customization_wallpaper_xml(text: str) -> str:
    """A "Homepage wallpaper" entry after KiwiFox's Menu entry, wired up by KiwiWallpaper.bindPreference."""
    anchor = 'android:key="kiwifox_menu"'
    if text.count(anchor) != 1:
        raise AnchorMissing(f"customization_preferences.xml: expected 1 occurrence of {anchor!r}, found {text.count(anchor)}")
    end = text.index("/>\n", text.index(anchor)) + len("/>\n")
    entry = (
        "        <!-- KiwiFox: theme artwork, a photo or a plain color behind the homepage (KiwiWallpaper) -->\n"
        "        <androidx.preference.Preference\n"
        '            android:key="kiwifox_wallpaper"\n'
        '            android:title="Homepage wallpaper"\n'
        '            android:summary="Theme artwork, your own photo, or a plain color"\n'
        '            app:iconSpaceReserved="false" />\n\n'
    )
    return text[:end] + "\n" + entry + text[end:].lstrip("\n")


def patch_nav_graph_wallpaper(text: str) -> str:
    return insert_before(
        text,
        '    <fragment\n        android:id="@+id/kiwiThemesFragment"\n',
        "    <fragment\n"
        '        android:id="@+id/kiwiWallpaperFragment"\n'
        '        android:name="org.mozilla.fenix.kiwifox.KiwiWallpaperFragment"\n'
        '        android:label="Homepage wallpaper" />\n',
        "nav_graph.xml wallpaper",
    )


# KiwiFox app icons (res/drawable-xxxhdpi/kiwifox_*, made by tools/make_kiwi_app_icons.py from Fluent Emoji, MIT): suffix, name, title.
KIWI_APP_ICONS = [
    ("KiwiFoxKiwi", "kiwi", "Kiwi Fox"),
]


def patch_app_icon_enum(text: str) -> str:
    """The KiwiFox icons as AppIcon entries: the round icon over the picker's default white."""
    entries = "".join(
        f"    {suffix}(\n"
        f'        aliasSuffix = "{suffix}",\n'
        f"        iconForegroundId = R.drawable.kiwifox_icon_{name},\n"
        f"        titleId = R.string.kiwifox_app_icon_{name},\n"
        "    ),\n"
        for suffix, name, _ in KIWI_APP_ICONS
    )
    return replace_once(
        text,
        "        titleId = R.string.alternative_app_icon_option_cool,\n    );\n",
        "        titleId = R.string.alternative_app_icon_option_cool,\n    ),\n\n    // KiwiFox\n"
        + entries.rstrip(",\n") + ";\n",
        "AppIcon KiwiFox entries",
    )


def patch_manifest_app_icons(text: str) -> str:
    """Launcher aliases for the KiwiFox icons, like Firefox's own (disabled until picked)."""
    aliases = "".join(
        "        <activity-alias\n"
        f'            android:name="${{applicationId}}.{suffix}"\n'
        '            android:enabled="false"\n'
        '            android:exported="true"\n'
        f'            android:icon="@mipmap/kiwifox_launcher_{name}"\n'
        f'            android:roundIcon="@mipmap/kiwifox_launcher_{name}"\n'
        '            android:targetActivity="HomeActivity">\n'
        "            <intent-filter>\n"
        '                <action android:name="android.intent.action.MAIN" />\n'
        '                <category android:name="android.intent.category.LAUNCHER" />\n'
        "            </intent-filter>\n"
        "            <meta-data\n"
        '                android:name="android.app.shortcuts"\n'
        '                android:resource="@xml/shortcuts" />\n'
        "        </activity-alias>\n"
        for suffix, name, _ in KIWI_APP_ICONS
    )
    return insert_before(
        text,
        '        <activity-alias\n            android:name="${applicationId}.AppCool"\n',
        "        <!-- KiwiFox app icons -->\n" + aliases,
        "AndroidManifest KiwiFox icon aliases",
    )


def patch_app_icon_strings(text: str) -> str:
    titles = "".join(f'    <string name="kiwifox_app_icon_{name}">{title}</string>\n' for _, name, title in KIWI_APP_ICONS)
    return insert_after(
        text,
        '    <string name="alternative_app_icon_group_featured">Featured</string>\n',
        "    <!-- KiwiFox: titles of the KiwiFox app icons -->\n" + titles,
        "strings.xml app icons",
    )


KIWI_APP_NAME = "KiwiFox"
KIWI_DEFAULT_ICON = "kiwi"  # the KIWI_APP_ICONS name used as the app's default icon


def patch_app_name(text: str) -> str:
    """The app's name (launcher label, and every string that uses @string/app_name) is KiwiFox."""
    return re.sub(
        r'(<string name="app_name" translatable="false">)[^<]*(</string>)',
        lambda m: m.group(1) + KIWI_APP_NAME + m.group(2),
        text,
        count=1,
    )


def patch_manifest_default_icon(text: str) -> str:
    """The KiwiFox icon is the app's default icon (the .App launcher alias takes the application's icon)."""
    return replace_once(
        text,
        '        android:icon="@mipmap/ic_launcher"\n'
        '        android:label="@string/app_name"\n'
        '        android:roundIcon="@mipmap/ic_launcher_round"\n',
        f'        android:icon="@mipmap/kiwifox_launcher_{KIWI_DEFAULT_ICON}"\n'
        '        android:label="@string/app_name"\n'
        f'        android:roundIcon="@mipmap/kiwifox_launcher_{KIWI_DEFAULT_ICON}"\n',
        "AndroidManifest default icon",
    )


def patch_app_icon_default(text: str) -> str:
    """The picker's Default entry shows the KiwiFox icon (the round icon over the picker's default white)."""
    return replace_once(
        text,
        "    AppDefault(\n"
        '        aliasSuffix = "App",\n'
        "        iconBackground = IconBackground.Color(colorResId = R.color.ic_launcher_background),\n",
        "    AppDefault(\n"
        '        aliasSuffix = "App",\n'
        f"        iconForegroundId = R.drawable.kiwifox_icon_{KIWI_DEFAULT_ICON},\n",
        "AppIcon default",
    )


def patch_homepage_wordmark(text: str) -> str:
    """The homepage shows the KiwiFox icon and the app's name in place of the Firefox logo and wordmark."""
    text = replace_once(
        text,
        "        painter = painterResource(getAttr(R.attr.fenixWordmarkLogo)),\n",
        f"        painter = painterResource(R.drawable.kiwifox_icon_{KIWI_DEFAULT_ICON}),\n",
        "WordmarkAndLogo logo",
    )
    return replace_once(
        text,
        "    Image(\n"
        "        modifier =\n"
        "            Modifier.semantics {\n"
        "                    testTagsAsResourceId = true\n"
        "                    testTag = HOMEPAGE_WORDMARK_TEXT\n"
        "                }\n"
        "                .height(dimensionResource(R.dimen.wordmark_text_height)),\n"
        "        painter = painterResource(getAttr(R.attr.fenixWordmarkText)),\n"
        "        colorFilter = color?.let { ColorFilter.tint(it) },\n"
        "        contentDescription = stringResource(R.string.app_name),\n"
        "    )\n",
        "    androidx.compose.material3.Text(\n"
        "        text = stringResource(R.string.app_name),\n"
        "        modifier =\n"
        "            Modifier.semantics {\n"
        "                testTagsAsResourceId = true\n"
        "                testTag = HOMEPAGE_WORDMARK_TEXT\n"
        "            },\n"
        "        color = color ?: androidx.compose.material3.MaterialTheme.colorScheme.onSurface,\n"
        "        style = androidx.compose.material3.MaterialTheme.typography.headlineMedium,\n"
        "        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,\n"
        "    )\n",
        "WordmarkAndLogo wordmark",
    )


def apply_identity_patches(root: Path) -> None:
    """KiwiFox's name and default icon."""
    for rel in (f"{FENIX}/res/values/static_strings.xml", "mobile/android/fenix/app/src/release/res/values/static_strings.xml"):
        patch(root, rel, patch_app_name)
    patch(root, f"{FENIX}/AndroidManifest.xml", patch_manifest_default_icon)
    patch(root, f"{FENIX}/java/org/mozilla/fenix/home/ui/WordmarkAndLogo.kt", patch_homepage_wordmark)
    icons = f"{FENIX}/java/org/mozilla/fenix/iconpicker/AppIcon.kt"
    if (root / icons).exists():
        patch(root, icons, patch_app_icon_default)


def apply_app_icon_patches(root: Path) -> None:
    """KiwiFox icons in Settings > Customize > App icon (Firefox 152+ app icon picker)."""
    icons = f"{FENIX}/java/org/mozilla/fenix/iconpicker"
    if not (root / f"{icons}/AppIcon.kt").exists():
        return
    patch(root, f"{icons}/AppIcon.kt", patch_app_icon_enum)
    patch(root, f"{FENIX}/AndroidManifest.xml", patch_manifest_app_icons)
    patch(root, f"{FENIX}/res/values/strings.xml", patch_app_icon_strings)


def apply_menu_patches(root: Path) -> None:
    """Settings > Customize > Menu: items to hide and a compact size. Firefox 162+ (the menu built from
    BrowserMenuConfiguration sections); needs patch_customization_xml and patch_nav_graph to have run."""
    if (root / f"{FENIX}/java/org/mozilla/fenix/components/menu/compose/MainMenu.kt").exists():
        return  # Firefox 159-161: a different menu, not customizable here.
    menu_fragment = f"{FENIX}/java/org/mozilla/fenix/components/menu/MenuFragment.kt"
    patch(root, menu_fragment, patch_menu_fragment_items)
    patch(root, menu_fragment, patch_menu_fragment_size)
    patch(root, f"{FENIX}/res/xml/customization_preferences.xml", patch_customization_menu_xml)
    patch(root, f"{FENIX}/res/navigation/nav_graph.xml", patch_nav_graph_menu)
    patch(root, f"{FENIX}/res/xml/customization_preferences.xml", patch_customization_wallpaper_xml)
    patch(root, f"{FENIX}/res/navigation/nav_graph.xml", patch_nav_graph_wallpaper)


def apply_parity_patches(root: Path) -> None:
    """Desktop surfaces beyond the toolbar: new tab page, menus and dropdown, header images, icons, focus field.
    Separate so an applied tree can take just these (`apply_kiwifox.py --parity-only <tree>`)."""
    patch(root, f"{FENIX}/java/org/mozilla/fenix/theme/FirefoxTheme.kt", patch_firefox_theme_mode)
    patch(root, f"{FENIX}/java/org/mozilla/fenix/home/HomeFragment.kt", patch_home_fragment_background)
    patch(root, f"{FENIX}/java/org/mozilla/fenix/home/ui/Homepage.kt", patch_homepage_scope)
    patch(root, f"{FENIX}/java/org/mozilla/fenix/home/ui/HomepageHeader.kt", patch_homepage_header)
    patch(root, f"{FENIX}/java/org/mozilla/fenix/home/toolbar/BrowserToolbarMiddleware.kt", patch_home_toolbar_private)
    patch(root, f"{FENIX}/java/org/mozilla/fenix/components/menu/compose/MenuDialogBottomSheet.kt", patch_menu_sheet_scope)
    patch(root, f"{FENIX}/java/org/mozilla/fenix/search/awesomebar/AwesomeBarComposable.kt", patch_awesomebar_scope)
    patch(root, f"{AC_TOOLBAR}/BrowserToolbar.kt", patch_browser_toolbar_header)
    patch(root, f"{AC_TOOLBAR}/ui/FullDisplayToolbar.kt", patch_browser_actions_attention)
    patch(root, f"{AC_TOOLBAR}/ActionContainer.kt", patch_action_container_icons)
    patch(root, f"{AC_TOOLBAR}/BrowserEditToolbar.kt", patch_edit_toolbar_focus_field)
    patch(root, f"{AC_TOOLBAR}/ui/InlineAutocompleteTextField.kt", patch_inline_autocomplete_focus_text)
    patch(root, f"{AC_TOOLBAR}/ui/FullDisplayToolbar.kt", patch_display_field_over_header)
    patch(root, f"{FENIX}/java/org/mozilla/fenix/tabstray/ui/TabManagementFragment.kt", patch_tabs_tray_scope)
    patch(root, f"{FENIX}/java/org/mozilla/fenix/tabstray/ui/TabManagementFragment.kt", patch_tabs_tray_system_bars)
    patch(root, f"{FENIX}/java/org/mozilla/fenix/tabstray/ui/tabitems/SharedTabItemUi.kt", patch_tab_outline)
    patch(root, f"{FENIX}/res/values/strings.xml", patch_amo_image_strings)


def apply_style_patches(root: Path) -> None:
    """Theme style (radius, font, sizes, scale). Separate so an already-applied tree can take just these
    (`apply_kiwifox.py --style-only <tree>`) after copy_sources/write_overlays."""
    base_theme = f"{AC_COMPOSE}/base/src/main/java/mozilla/components/compose/base/theme"
    patch(root, f"{base_theme}/AcornTheme.kt", patch_acorn_theme)
    patch(root, f"{AC_TOOLBAR}/ui/FullDisplayToolbar.kt", patch_full_display_toolbar)
    patch(root, f"{AC_TOOLBAR}/BrowserEditToolbar.kt", patch_edit_toolbar)
    patch(root, f"{AC_TOOLBAR}/ui/Origin.kt", patch_origin)
    patch(root, f"{AC_TOOLBAR}/ui/InlineAutocompleteTextField.kt", patch_inline_autocomplete)
    patch(root, f"{FENIX}/java/org/mozilla/fenix/HomeActivity.kt", patch_home_activity_scale)
    patch(root, f"{FENIX}/res/values/strings.xml", patch_style_strings)
    patch(root, f"{FENIX}/res/values/strings.xml", patch_amo_catalog_strings)


def patch_main_menu_update(text: str) -> str:
    """"Update KiwiFox" at the top of the main menu while a newer build is waiting (KiwiUpdateMenuItem)."""
    return insert_before(
        text,
        "        if (accessPoint == MenuAccessPoint.Home && showBanner) {\n",
        "        org.mozilla.fenix.kiwifox.KiwiUpdateMenuItem()\n\n",
        "MainMenu banner",
    )


def patch_menu_fragment_update(text: str) -> str:
    """Firefox 162+ (no MainMenu.kt; the menu body is android-components' `Menu`): "Update KiwiFox" above
    the menu, in the bottom sheet's Column, with the side padding of the menu groups."""
    return insert_before(
        text,
        "                    Menu(\n                        store = menuStore,\n",
        "                    Box(modifier = Modifier.padding(horizontal = FirefoxTheme.layout.space.static200)) {\n"
        "                        org.mozilla.fenix.kiwifox.KiwiUpdateMenuItem()\n"
        "                    }\n",
        "MenuFragment Menu",
    )


def patch_settings_update(text: str) -> str:
    """A "KiwiFox update" entry at the top of Settings, filled in and wired up by KiwiUpdateUi.kt."""
    anchor = 'android:key="@string/pref_key_sync_debug"'
    if text.count(anchor) != 1:
        raise AnchorMissing(f"preferences.xml: expected 1 occurrence of {anchor!r}, found {text.count(anchor)}")
    end = text.index("/>\n", text.index(anchor)) + len("/>\n")
    entry = (
        "\n    <!-- KiwiFox: installed build and waiting update (KiwiUpdateUi.bindUpdatePreference) -->\n"
        "    <androidx.preference.Preference\n"
        '        app:iconSpaceReserved="false"\n'
        '        android:key="kiwifox_update"\n'
        '        android:title="KiwiFox updates" />\n'
    )
    return text[:end] + entry + text[end:]


def patch_version_kiwifox(text: str) -> str:
    """Name the KiwiFox build in the app's version (Android's app info, Firefox's About screen):
    versionName "<Firefox version> · KiwiFox <build>", and a versionCode that grows with the build number
    (2,100,000,000 + minutes since 2026-11-01 UTC; above Fennec-style codes), so every newer KiwiFox build,
    local or from GitHub, installs as an update. The build number is assets/kiwifox/build.json (build.sh, CI)."""
    return insert_after(
        text,
        "                output.versionCode.set(versionCodeOverride)\n",
        "                // KiwiFox: the build stamp written by build.sh / the GitHub workflow.\n"
        '                def kiwiStamp = file("src/main/assets/kiwifox/build.json")\n'
        "                if (kiwiStamp.exists()) {\n"
        # Read through Gradle's providers, so the configuration cache sees the stamp as an input: read
        # directly, a cached configuration kept the first build's number (every dev build since had the
        # same versionCode, and Android then refused it as older than a GitHub build).
        "                    def kiwiBuild = new groovy.json.JsonSlurper().parseText(providers.fileContents(layout.projectDirectory.file(\"src/main/assets/kiwifox/build.json\")).asText.get()).build.toString()\n"
        "                    def kiwiTime = java.time.LocalDateTime.parse(kiwiBuild, java.time.format.DateTimeFormatter.ofPattern(\"yyyyMMddHHmm\"))\n"
        "                    def kiwiMinutes = java.time.Duration.between(java.time.LocalDateTime.of(2026, 11, 1, 0, 0), kiwiTime).toMinutes()\n"
        "                    output.versionCode.set((2100000000L + kiwiMinutes) as int)\n"
        '                    output.versionName.set("${versionName} · KiwiFox ${kiwiBuild}".toString())\n'
        "                }\n",
        "build.gradle versionCode override",
    )


def apply_update_patches(root: Path) -> None:
    """KiwiFox updates surfaced like browser updates. Separate so an applied tree can take just these
    (`apply_kiwifox.py --update-only <tree>`) after copy_sources."""
    main_menu = f"{FENIX}/java/org/mozilla/fenix/components/menu/compose/MainMenu.kt"
    if (root / main_menu).exists():  # Firefox 159-161
        patch(root, main_menu, patch_main_menu_update)
    else:
        patch(root, f"{FENIX}/java/org/mozilla/fenix/components/menu/MenuFragment.kt", patch_menu_fragment_update)
    patch(root, f"{FENIX}/res/xml/preferences.xml", patch_settings_update)
    patch(root, "mobile/android/fenix/app/build.gradle", patch_version_kiwifox)


def patch_settings_history_import(text: str) -> str:
    """An "Import browsing history" entry in Settings > More, wired up by KiwiHistoryImportFragment.kt
    (bindHistoryImportPreference). Sits after Firefox's own hidden "Import bookmarks" entry."""
    anchor = 'android:key="@string/pref_key_import_bookmarks"'
    if text.count(anchor) != 1:
        raise AnchorMissing(f"preferences.xml: expected 1 occurrence of {anchor!r}, found {text.count(anchor)}")
    end = text.index("/>\n", text.index(anchor)) + len("/>\n")
    entry = (
        "        <!-- KiwiFox: Chrome / Chromium history file import (KiwiHistoryImportFragment) -->\n"
        "        <androidx.preference.Preference\n"
        '            android:key="kiwifox_history_import"\n'
        '            app:iconSpaceReserved="false"\n'
        '            android:title="Import browsing history"\n'
        '            android:summary="From Chrome (Google Takeout) or the History file of a computer browser" />\n'
    )
    return text[:end] + entry + text[end:]


def patch_nav_graph_history_import(text: str) -> str:
    return insert_before(
        text,
        '    <fragment\n        android:id="@+id/kiwiThemesFragment"\n',
        "    <fragment\n"
        '        android:id="@+id/kiwiHistoryImportFragment"\n'
        '        android:name="org.mozilla.fenix.kiwifox.KiwiHistoryImportFragment"\n'
        '        android:label="Import browsing history" />\n',
        "nav_graph.xml history import",
    )


def patch_settings_share_import(text: str) -> str:
    """An "Import from Chrome (Wi-Fi)" entry in Settings > More, under the history-import entry; wired up by
    KiwiShareImportFragment.kt (bindShareImportPreference). Pulls the encrypted bundle off the LAN share."""
    anchor = 'android:key="kiwifox_history_import"'
    if text.count(anchor) != 1:
        raise AnchorMissing(f"preferences.xml: expected 1 occurrence of {anchor!r}, found {text.count(anchor)}")
    end = text.index("/>\n", text.index(anchor)) + len("/>\n")
    entry = (
        "        <!-- KiwiFox: pull the encrypted Chrome bundle off the Wi-Fi share (KiwiShareImportFragment) -->\n"
        "        <androidx.preference.Preference\n"
        '            android:key="kiwifox_share_import"\n'
        '            app:iconSpaceReserved="false"\n'
        '            android:title="Import from Chrome (Wi-Fi)"\n'
        '            android:summary="Pull bookmarks, history and passwords from the PC share in one step" />\n'
    )
    return text[:end] + entry + text[end:]


def patch_nav_graph_share_import(text: str) -> str:
    return insert_before(
        text,
        '    <fragment\n        android:id="@+id/kiwiThemesFragment"\n',
        "    <fragment\n"
        '        android:id="@+id/kiwiShareImportFragment"\n'
        '        android:name="org.mozilla.fenix.kiwifox.KiwiShareImportFragment"\n'
        '        android:label="Import from Chrome (Wi-Fi)" />\n',
        "nav_graph.xml share import",
    )


def apply_import_patches(root: Path) -> None:
    """Chrome import: browsing-history-from-file and the Wi-Fi share pull. Separate so an applied tree can take
    just these (`apply_kiwifox.py --import-only <tree>`) after copy_sources. Needs patch_nav_graph and
    patch_settings_groups to have run."""
    patch(root, f"{FENIX}/res/xml/preferences.xml", patch_settings_history_import)
    patch(root, f"{FENIX}/res/navigation/nav_graph.xml", patch_nav_graph_history_import)
    patch(root, f"{FENIX}/res/xml/preferences.xml", patch_settings_share_import)
    patch(root, f"{FENIX}/res/navigation/nav_graph.xml", patch_nav_graph_share_import)


def main() -> None:
    if len(sys.argv) == 3 and sys.argv[1] == "--import-only":
        root = Path(sys.argv[2]).resolve()
        try:
            copy_sources(root)
            apply_import_patches(root)
        except AnchorMissing as e:
            sys.exit(f"APPLY FAILED: {e}")
        return
    if len(sys.argv) == 3 and sys.argv[1] == "--update-only":
        root = Path(sys.argv[2]).resolve()
        try:
            copy_sources(root)
            apply_update_patches(root)
        except AnchorMissing as e:
            sys.exit(f"APPLY FAILED: {e}")
        return
    if len(sys.argv) == 3 and sys.argv[1] == "--parity-only":
        root = Path(sys.argv[2]).resolve()
        try:
            copy_sources(root)
            apply_parity_patches(root)
        except AnchorMissing as e:
            sys.exit(f"APPLY FAILED: {e}")
        return
    if len(sys.argv) == 3 and sys.argv[1] == "--style-only":
        root = Path(sys.argv[2]).resolve()
        try:
            copy_sources(root)
            write_overlays(root)
            apply_style_patches(root)
        except AnchorMissing as e:
            sys.exit(f"APPLY FAILED: {e}")
        return
    if len(sys.argv) not in (2, 3):
        sys.exit(__doc__)
    root = Path(sys.argv[1]).resolve()
    app = json.loads(read(Path(sys.argv[2]) if len(sys.argv) == 3 else HERE / "app.json"))
    try:
        copy_sources(root)
        write_overlays(root)
        patch(root, f"{FENIX}/java/org/mozilla/fenix/theme/FirefoxTheme.kt", patch_firefox_theme)
        patch(root, f"{FENIX}/java/org/mozilla/fenix/settings/CustomizationFragment.kt", patch_customization_fragment)
        patch(root, f"{FENIX}/res/xml/customization_preferences.xml", patch_customization_xml)
        patch(root, f"{FENIX}/res/navigation/nav_graph.xml", patch_nav_graph)
        patch(root, f"{FENIX}/res/values/strings.xml", patch_strings)
        patch(root, f"{FENIX}/res/values/preference_keys.xml", patch_preference_keys)
        patch(root, f"{FENIX}/java/org/mozilla/fenix/HomeActivity.kt", patch_home_activity)
        patch(root, f"{FENIX}/java/org/mozilla/fenix/HomeActivity.kt", patch_home_activity_windows)
        patch(root, f"{FENIX}/java/org/mozilla/fenix/components/toolbar/BrowserToolbarMiddleware.kt", patch_toolbar_middleware)
        patch(root, f"{FENIX}/res/xml/customization_preferences.xml", patch_customization_toolbar_xml)
        patch(root, f"{FENIX}/res/xml/preferences.xml", patch_settings_groups)
        patch(root, "mobile/android/fenix/app/nimbus.fml.yaml", patch_import_flags_nimbus)
        patch(root, f"{FENIX}/java/org/mozilla/fenix/utils/Settings.kt", patch_import_flags_settings)
        patch(root, f"{FENIX}/java/org/mozilla/fenix/utils/Settings.kt", patch_home_button_settings)
        patch(root, "mobile/android/fenix/app/build.gradle", lambda t: patch_app_identity(t, app))
        apply_style_patches(root)
        apply_parity_patches(root)
        apply_update_patches(root)
        apply_import_patches(root)
        apply_menu_patches(root)
        apply_app_icon_patches(root)
        apply_identity_patches(root)
    except AnchorMissing as e:
        sys.exit(f"APPLY FAILED: {e}")


if __name__ == "__main__":
    main()
