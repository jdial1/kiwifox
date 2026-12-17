# KiwiFox

Firefox for Android built from each stable release tag with **runtime toolbar
themes**: a picker under Settings > Customize > Toolbar themes, bundled themes,
and an importer that takes links (addons.mozilla.org themes, r/FirefoxCSS Reddit
posts, GitHub repos) or files (.xpi/.zip/manifest.json/userChrome.css). No
LTS/ESR channel exists for Android, so stable is the target.

```
apply_kiwifox.py  Firefox tree + app.json  ->  KiwiFox sources, bundled theme assets, anchored edits
kiwifox-src/      the Kotlin added to Fenix (org.mozilla.fenix.kiwifox) + FirefoxTheme hook
theme/*.json      bundled themes (copied to assets/kiwifox/themes/)
import_theme.py   desktop theme -> theme JSON, for adding bundled themes (same rules as the in-app importer)
build.yml         daily: new FIREFOX_*_RELEASE tag -> apply -> build -> sign -> GitHub release
```

## Quick start (local test build)

```
./local_build.sh FIREFOX_159_0_1_RELEASE
adb install -r kiwifox-FIREFOX_159_0_1_RELEASE.apk
```

Bundled themes: `theme/kiwi.json`, `theme/cascade.json` (Rosé Pine),
`theme/materialfox.json` (light only), `theme/alpenglow.json`,
`theme/catppuccin.json` (Latte light, Mocha dark, Mauve accent; made by `tools/catppuccin_theme.py`).
"Adaptive (website color)" in the theme list paints the toolbar and status bar in each website's
`theme-color` (else the page background at the top), like the desktop add-on Adaptive Tab Bar Color:
`KiwiAdaptive.kt` and the built-in extension in `assets/extensions/kiwifox-adaptive/`.
`themes-desktop/*.zip` are the same themes as desktop static themes.

## Screenshots

Each theme in light (left) and dark (right) mode: the address bar, the edit-mode address bar, a homepage card with chips and a button, and the main-menu sheet. They are rendered by `KiwiThemeScreenshotTest` with the real android-components toolbar and the patched Firefox/Acorn theme (Robolectric native graphics, 360 dp phone frame), not captured from a device. Regenerate with `run-mach.cmd /f/kiwifox/screenshots.sh` and `python tools/contact_sheets.py F:/kiwifox-dl/shots docs/screenshots`.

How these compare with the same themes on desktop Firefox, and which theme keys are still
not mapped: [docs/desktop-vs-mobile.md](docs/desktop-vs-mobile.md).

### Bundled themes

**Firefox default (no theme)**

![Firefox default (no theme)](docs/screenshots/firefox-default.png)

**Alpenglow**

![Alpenglow](docs/screenshots/bundled-alpenglow.png)

**Cascade**

![Cascade](docs/screenshots/bundled-cascade.png)

**Chrome**: measured from Google Chrome 157

![Chrome](docs/screenshots/bundled-chrome.png)

**Edge**: approximate, see [Browser look-alikes](#browser-look-alikes)

![Edge](docs/screenshots/bundled-edge.png)

**Firefox (desktop)**: measured from desktop Firefox 159's default theme

![Firefox (desktop)](docs/screenshots/bundled-firefox-desktop.png)

**Kiwi**

![Kiwi](docs/screenshots/bundled-kiwi.png)

**Kiwi (Material You green)**

![Kiwi (Material You green)](docs/screenshots/bundled-kiwi-green.png)

**Materialfox**

![Materialfox](docs/screenshots/bundled-materialfox.png)

### Browser look-alikes

Three bundled themes copy other browsers' chrome. Their sources are plain desktop theme manifests in
[`themes-desktop/manifests/`](themes-desktop/manifests), converted by the app's own converter
(`gen-bundled.sh`), so they also show what any `manifest.json` theme can carry over.

| Theme | Reference | What was matched |
|---|---|---|
| Chrome | Chrome 157 on Windows, light and dark, captured with `tools/browser_shots.py` | tab strip `#D3E3FD` / `#1F2020`, toolbar, pill omnibox `#EDF2FA` / `#282828`, `#0B57D0` / `#A8C7FA` focus ring, icon and text greys, white / `#3C3C3C` new tab page |
| Firefox (desktop) | desktop Firefox 159's default theme, captured with `tools/desktop_shots.py` | lavender-to-peach window gradient behind a translucent toolbar, pill address bar with a 1 px border, `#764EDD` / `#B89CFF` focus ring, new tab page and menus |
| Edge | **approximate**: Edge crashed on launch on the capture PC | Stylefox's *Microsoft Edge Light* and the community *Edge Dark* AMO themes, moved to Edge's current Fluent look: grey title bar, white toolbar, 8 dp rounded-rectangle address bar, Fluent blue `#0F6CBD` / `#479EF5` |

Desktop (top) vs. KiwiFox (bottom), light and dark:

![Chrome vs KiwiFox](docs/compare/browser-chrome.png)

![Firefox desktop vs KiwiFox](docs/compare/browser-firefox-desktop.png)

The Chrome dark new tab page has a white search box over dark shortcut tiles. Fenix draws its search
box and its cards in a single color, so the cards stay dark.

### Popular image themes (addons.mozilla.org)

Listed in the app under *Popular image themes*. Most of desktop's most-used themes are artwork:
header images, animated APNG / GIF, or a window-wide gradient. KiwiFox draws the theme header as one
band across the status bar and toolbar (desktop: tab strip and toolbar), behind the theme's
translucent toolbar and address field, and plays animated images. Each image: desktop Firefox 159
on top, KiwiFox below, light and dark.

**[Ash](https://addons.mozilla.org/en-US/firefox/addon/nova-ash/)** · 319,372 users · Firefox's Nova gradient, sized to the whole window (`backgrounds_area: window`)

![Ash](docs/compare/image-nova-ash.png)

**[Dark space](https://addons.mozilla.org/en-US/firefox/addon/nicothin-space/)** · 98,209 users · animated GIF starfield

![Dark space](docs/compare/image-dark-space.png)

**[Spirited Away (Animated)](https://addons.mozilla.org/en-US/firefox/addon/spirited-away-animated/)** · 28,373 users · animated APNG across the header

![Spirited Away (Animated)](docs/compare/image-spirited-away.png)

**[Praise the sun (animated)](https://addons.mozilla.org/en-US/firefox/addon/praisethesun/)** · 29,830 users · animated APNG knights at both ends, colored field border, green icons

![Praise the sun (animated)](docs/compare/image-praisethesun.png)

**[Nyan Cat (Animated)](https://addons.mozilla.org/en-US/firefox/addon/nyan-cat-animated/)** · 27,450 users · Nyan Cat and rainbow over a repeating starfield

![Nyan Cat (Animated)](docs/compare/image-nyan-cat.png)

**[Blue Nebula Space Theme](https://addons.mozilla.org/en-US/firefox/addon/blue-nebula-space-theme/)** · 16,351 users · nebula photo repeated across the header

![Blue Nebula Space Theme](docs/compare/image-blue-nebula.png)

### Popular Firefox themes (addons.mozilla.org)

Listed in the app under *Popular Firefox themes* with an Add button. Picked from the 100 most-used
AMO static themes (2026-11-10) by `tools/amo_survey.py` + `tools/pick_distinct.py`: no images (Android
drops them), URL text readable without correction, a visible address field, and at least CIE ΔE 25 from
every other theme here. `AmoCatalogTest` imports each `.xpi` through the app's importer. They have no
dark palette, so dark mode looks the same (as on desktop). Mozilla's Nova and Profiles families rank
higher but are image-based or near-stock tints.

**[Activist – Balanced](https://addons.mozilla.org/en-US/firefox/addon/activist-balanced_/)** · 316,320 users

![Activist – Balanced](docs/screenshots/amo-activist-balanced.png)

**[Visionary – Balanced](https://addons.mozilla.org/en-US/firefox/addon/visionary-balanced/)** · 196,904 users

![Visionary – Balanced](docs/screenshots/amo-visionary-balanced.png)

**[Expressionist – Balanced](https://addons.mozilla.org/en-US/firefox/addon/expressionist-balanced/)** · 103,127 users

![Expressionist – Balanced](docs/screenshots/amo-expressionist-balanced.png)

**[Innovator – Balanced](https://addons.mozilla.org/en-US/firefox/addon/innovator-balanced/)** · 86,019 users

![Innovator – Balanced](docs/screenshots/amo-innovator-balanced.png)

**[Playmaker – Balanced](https://addons.mozilla.org/en-US/firefox/addon/playmaker-balanced/)** · 81,906 users

![Playmaker – Balanced](docs/screenshots/amo-playmaker-balanced.png)

**[Dreamer – Bold](https://addons.mozilla.org/en-US/firefox/addon/dreamer-bold/)** · 54,865 users

![Dreamer – Bold](docs/screenshots/amo-dreamer-bold.png)

**[Cheers – Soft](https://addons.mozilla.org/en-US/firefox/addon/cheers-soft/)** · 45,848 users

![Cheers – Soft](docs/screenshots/amo-cheers-soft.png)

**[Visionary – Bold](https://addons.mozilla.org/en-US/firefox/addon/visionary-bold/)** · 37,011 users

![Visionary – Bold](docs/screenshots/amo-visionary-bold.png)

**[Playmaker – Bold](https://addons.mozilla.org/en-US/firefox/addon/playmaker-bold/)** · 27,452 users

![Playmaker – Bold](docs/screenshots/amo-playmaker-bold.png)

**[Cheers – Bold](https://addons.mozilla.org/en-US/firefox/addon/cheers-bold/)** · 21,395 users

![Cheers – Bold](docs/screenshots/amo-cheers-bold.png)

<details>
<summary><b>r/FirefoxCSS catalogue themes, as the importer converts them</b> (colors + layout)</summary>

**ArcWTF**

![ArcWTF](docs/screenshots/catalog-arcwtf.png)

**Cascade**

![Cascade](docs/screenshots/catalog-cascade.png)

**FF-ULTIMA**

![FF-ULTIMA](docs/screenshots/catalog-ff-ultima.png)

**Firefox GNOME theme**

![Firefox GNOME theme](docs/screenshots/catalog-firefox-gnome-theme.png)

**Firefox-Mod-Blur**

![Firefox-Mod-Blur](docs/screenshots/catalog-firefox-mod-blur.png)

**Firefox-UI-Fix (Lepton)**

![Firefox-UI-Fix (Lepton)](docs/screenshots/catalog-firefox-ui-fix.png)

**MaterialFox**

![MaterialFox](docs/screenshots/catalog-materialfox.png)

**ShyFox**

![ShyFox](docs/screenshots/catalog-shyfox.png)

**SimpleFox**

![SimpleFox](docs/screenshots/catalog-simplefox.png)

**WaveFox**

![WaveFox](docs/screenshots/catalog-wavefox.png)

</details>


## How the runtime theme works

* `KiwiThemeManager` loads bundled (assets) and imported (`filesDir/kiwifox/themes`)
  themes and keeps the selection in the `kiwifox` SharedPreferences as Compose state.
* `FirefoxTheme.kt` (Fenix's root theme) applies the selected theme's Material
  roles to the light and dark color schemes; the Compose toolbar reads those
  roles (`surface`, `surfaceContainerHighest`, `onSurface`, ...). Switching is
  instant. Private mode keeps Firefox's purple.
* `ThemeImporter` resolves a link to a manifest or CSS, `ThemeConverter` is a
  Kotlin port of `import_theme.py` (same desktop rules and contrast checks),
  `CssThemeExtractor` a port of `tools/css_theme_colors.py` (strict `:root`
  resolver). userChrome.css themes that depend on an AMO theme or browser state
  are refused with the reason shown in the app.
* Firefox Color share links are refused: their payload is LZMA-compressed; export
  the theme from Firefox Color and import the file.
* Besides colors, a theme has a `style` (radius, font, sizes, scale); see
  [Layout: radius, font, sizes, scale](#layout-radius-font-sizes-scale).
* `inject_theme.py` is the old one-theme-per-APK injector, kept for reference.

## Layout: radius, font, sizes, scale

Desktop themes change more than colors. Fenix hard-codes those things (the URL
pill is `CircleShape`, 48 dp, fixed `sp`; `AcornTheme` pins its shapes and a
static typography), so a theme could not reach them. Now a theme JSON may carry a
`style` object, every key optional (absent = stock Firefox for Android):

| Key | Range | Applied by |
|---|---|---|
| `fieldRadius` | dp, `-1` = pill | address field shape (display and edit toolbar) |
| `fieldHeight` | 36..48 dp | address field inside the toolbar's fixed 48 dp slot (web content offsets are unchanged) |
| `fieldBorderWidth` | 0..3 dp | field border; colors are the light/dark `fieldBorder` / `fieldBorderFocus` roles |
| `cornerScale` | 0..3 | Material shapes (menus, cards, dialogs, buttons that use `MaterialTheme.shapes`) |
| `fontFamily` | an Android family (`monospace`, `serif`, `sans-serif-condensed`, ...) | all Compose text (Acorn + Material typography, URL text) and XML text via a generated `KiwiFoxFont_*` overlay |
| `fontFile` | a `.ttf`/`.otf` imported in the app | Compose text only (XML has no runtime font hook) |
| `textScale` | 0.8..1.4 | activity `fontScale` (XML and Compose) |
| `uiScale` | 0.8..1.25 | activity `densityDpi`, like desktop `layout.css.devPixelsPerPx`; web content keeps its own zoom |

How it reaches the UI: `KiwiThemeManager` merges the theme's style with the
user's per-theme overrides and publishes it as `KiwiStyles.current` (snapshot
state in android-components `compose-base`, file `KiwiStyle.kt`). `apply_kiwifox.py`
patches `AcornTheme` (shapes, Material typography, `AcornTheme.typography`) and
the browser toolbar (`FullDisplayToolbar`, `BrowserEditToolbar`, `Origin`,
`InlineAutocompleteTextField`) to read it, and `HomeActivity.attachBaseContext`
to apply the scales. Radius, height, border and corner changes are instant;
text/interface scale and the XML font recreate the activity.

**From desktop themes** (`CssStyleExtractor`, Kotlin only): reads rules on
`.urlbar-background`/`#urlbar-background`/`#urlbar`/the input container, `.tab-background`,
panels and chrome root selectors, plus `--urlbar-height`, `--urlbar-border-radius`,
`--tab-border-radius`, `--toolbarbutton-border-radius`, `--arrowpanel-border-radius`,
`--border-radius-*`, and from the theme's `user.js` `browser.uidensity` and
`layout.css.devPixelsPerPx`. Cascade order is respected (`!important`, specificity,
source order), CSS nesting is walked, `:not(...)` counts as true and state
selectors (`[focused]`, `:hover`, ...) are skipped. Desktop px map to Android with
the 32 px desktop bar = 48 dp: heights scale by 1.5, a radius keeps its ratio to
the bar height (≥ half = pill). Fonts map by name (JetBrains Mono -> `monospace`,
Georgia -> `serif`, ...); fonts Android lacks fall back as desktop would, and
the note says to import the `.ttf`. AMO manifests contribute only the border
colors (`toolbar_field_border`, `_focus`), as on desktop.

**Style editor**: Settings > Customize > Toolbar themes > Style edits the
selected theme (or Firefox default): round/corner radius, field height, border,
corner scale, text size, interface scale, font (Android families or an imported
`.ttf`). Reset returns to the theme's values.

Catalogue results (unit test `catalogue layouts`, 2026-11-10):

| Theme | Style on Android |
|---|---|
| ArcWTF | pill field, 42 dp tall (28 px desktop bar) |
| FF-ULTIMA, Firefox-Mod-Blur | 15 dp field corners, corners ×2.5 |
| Firefox-UI-Fix | 12 dp field corners |
| MaterialFox | pill field, corners ×2 |
| ShyFox | 17 dp field corners, corners ×2.88 |
| Cascade | corners ×2 (its 8 px radius); field keeps desktop's default radius |
| GNOME theme | 13 dp field corners (9 px on a 34 px bar), corners ×2.25 |
| SimpleFox | square corners (×0) |
| WaveFox | nothing (all layout behind `-moz-pref()` toggles) |

None of the ten sets a chrome font. Still not mapped: tab strip/sidebar layout,
toolbar button placement, icon recolouring (the toolbar uses one `onSurface`
for text and icons), Fenix Compose code that hard-codes its own
`RoundedCornerShape(...)` instead of `MaterialTheme.shapes`, and Material
shapes in XML screens.

`tools/check_apply_pristine.sh` runs the full `apply_kiwifox.py` on `git HEAD`
copies of every patched upstream file and checks the result equals the build tree.

## What can be imported

| Source | Supported | Notes |
|---|---|---|
| AMO static themes (`manifest.json` `theme` key) | yes | `.xpi`, `.zip` or bare manifest |
| Firefox Color exports | yes | same format; its broken `.xpi` export is fine for us, only `manifest.json` is read |
| Mozilla bundled themes (Alpenglow) | yes | tested; uses `hsla()` and `theme_experiment` keys |
| Mozilla Light/Dark | n/a | they define no colors, only `color_scheme`; pick the mode in Firefox settings |
| r/FirefoxCSS `userChrome.css` themes (GitHub repo, `.css`, or a zipped `chrome` folder) | partly | colors from literal `:root` values (see below), layout from rules and `user.js` (see Layout), toolbar icons from `list-style-image` (see Icons) |

## Icons and the homepage wallpaper

A userChrome.css theme's toolbar icons come along: the `list-style-image` (or mask / background image) it
sets on desktop's `#back-button`, `#forward-button`, `#reload-button`, `#stop-button`, `#home-button`,
`#PanelUI-menu-button`, `#new-tab-button`, `#star-button`, `#reader-mode-button`, `#translations-button`
and `#tracking-protection-icon` replaces the Android toolbar icon that does the same job
(`CssIconExtractor`). Files relative to the CSS, `data:` URLs and `var()` values all work; Firefox's own
icons (`chrome://`) are left alone. SVG icons are drawn by `KiwiSvg` (paths and basic shapes, fill and
stroke, groups with transforms); `context-fill`, `currentColor` or no paint takes the toolbar's icon
color, fixed colors stay. PNG, JPEG, WebP and GIF icons keep their own colors. The toolbar reads them
through `KiwiIcons` (android-components), patched into `ActionContainer.kt`.

The icon pack is a separate choice from the theme (Toolbar themes, the "Icon pack" dropdown under
"Theme", `KiwiIconPacks`): **From theme** (default: the theme's own icons, else Firefox's), **Firefox**,
**Chrome** (Material Symbols, Apache 2.0) and **Edge** (Fluent UI System Icons, MIT), both bundled in
`assets/kiwifox/icons/` with a NOTICE, plus one pack per installed theme that has icons, usable with any
theme. Each installed theme's row shows a toolbar preview in its colors with the chosen pack.

Settings > Customize > Homepage wallpaper (`KiwiWallpaper`) picks what is behind the homepage: the
theme's artwork (default: an image theme's header picture continues down the page), a photo from the
phone (cropped to fill, under a veil of the page color whose strength the Dim slider sets, so the
theme's homepage text stays readable), or the plain new tab page color. The photo replaces Firefox's own
wallpaper (in 162 the default one is an opaque gradient); with the other two choices, a wallpaper chosen in
Firefox's Wallpapers setting still draws on top.

**Live wallpapers** (`KiwiLiveWallpapers.kt`) are animated scenes in the spirit of popular Wallpaper
Engine wallpapers, drawn in code (no pictures, no network): Rain on glass, Starry night, Aurora, Fireflies,
Retro sunset, Ocean waves and Kiwi drift. Like the photo, a live wallpaper replaces Firefox's wallpaper and
takes the Dim veil. It animates only while the homepage is on screen, and stands still when the system's
animations are off.

Six more live wallpapers are looping animations: Night kitchen, Rooftop, Hex grid, Rainbow rings, Coral cube
and Violet cube. The source GIFs are in `tools/loop-src/`; `tools/make_loop_wallpapers.py` converts them to
animated WebP at 1080 px wide and prints each one's top and bottom edge colors. The phone plays them with
`AnimatedImageDrawable`, scaled to fit without stretching, and fills the screen above and below with the edge
colors (`KiwiLoopWallpaper.kt`).

## Moving in from Chrome (history, passwords, bookmarks)

Google gives no other browser access to Chrome sync, so nothing here signs in to Google; data comes over
as files.

| Data | Where | File |
|---|---|---|
| History | Settings > Import browsing history (KiwiFox) | Google Takeout's Chrome export (the `.zip`, or `History.json` / `BrowserHistory.json` inside), or the `History` SQLite file from a desktop Chrome / Edge / Brave / Opera / Vivaldi profile folder |
| Passwords | Settings > Passwords > menu > Import from file (Firefox's own, switched on by `apply_kiwifox.py`) | `.csv` with `url`, `username`, `password` columns, as Chrome exports it |
| Bookmarks | Bookmarks > menu > Import from file (same) | bookmarks `.html` |

History import (`ChromeHistory.kt` readers, `KiwiHistoryImporter.kt`, `KiwiHistoryImportFragment.kt`):
files are read as a stream, only dated http(s) page loads are kept (no frames, `chrome://` pages or
undated rows), and visits are written with their original dates through `kiwiImportVisits`
(`KiwiHistoryImport.kt`, added to android-components' `browser-storage-sync` because the places
connection that accepts a date is internal to that module). A visit already stored with the same URL and
millisecond is skipped, so a file can be imported twice. Visits are local ones: Firefox sync uploads them
with a Mozilla account. `apply_kiwifox.py --import-only <tree>` adds just this to an applied tree;
`run-mach.cmd /f/kiwifox/import-test.sh` runs its tests and the release compile.

## Desktop rules mirrored (Firefox 159 source)

| Rule | Desktop source |
|---|---|
| Color syntax: hex, `rgb()`/`rgba()`, `hsl()`/`hsla()`, RGB arrays, CSS names | `LightweightThemeManager.sys.mjs` `loadColors()` |
| Missing/transparent `frame` -> white, alpha dropped | `LightweightThemeConsumer.sys.mjs` `--lwt-accent-color` |
| Missing `toolbar_field` -> `rgba(255,255,255,0.8)` layered over the bar | `toolbar_field` `fallbackColor` |
| Missing `toolbar_field_text` -> black | `toolbar_field_text` `fallbackColor` |
| `dark_theme` block -> dark scheme; absent -> same colors both modes | `ext-theme.js` `darkDetails: manifest.dark_theme` |
| Unknown keys: warn and ignore | `loadColors()` default branch |

## Android limits (reported by the importer, never hidden)

* Mapped desktop keys: the toolbar and address field (`frame`, `toolbar`,
  `toolbar_field*`), the new tab page (`ntp_*`), menus and the address bar
  dropdown (`popup*`), toolbar icons (`icons`, `icons_attention`) and header
  images; see [docs/desktop-vs-mobile.md](docs/desktop-vs-mobile.md) for where
  each lands and how close it measures to desktop. Tab, sidebar and bookmarks
  bar keys have no Android surface and are listed as `dropped:`; so are SVG
  header images in imported themes (Android cannot decode SVG).
* Android has one bar where desktop has the tab strip + toolbar. The bar is
  `toolbar` layered over `frame` (and the header images); the status bar takes
  the tab strip's color.
* Icons inside the address field use the URL text color (as on desktop). The
  importer replaces URL text below 4.5:1 on the field or 3:1 on the bar.
* Settings screens and other XML-based views keep Firefox's own colors for
  imported themes, as desktop's Settings page ignores themes.

## Why userChrome.css themes are rejected

Firefox for Android's interface is native Kotlin/Jetpack Compose
(`mobile/android/android-components/components/compose/browser-toolbar`).
Gecko renders only web content there, so there is no `#nav-bar`, `#urlbar`
or `.tabbrowser-tab` for CSS selectors to match, and no
`toolkit.legacyUserProfileCustomizations.stylesheets` support in the Android
prefs.

Extracting colors from the CSS instead was tested on 12 popular themes
(cascade, ShyFox, WaveFox, edge-frfox, firefox-gnome-theme, Firefox-UI-Fix,
MaterialFox, minimal-functional-fox, SimpleFox, Firefox-Mod-Blur,
firefox-one, FF-ULTIMA) with a `:root` variable resolver that understands
`var()` chains, `light-dark()` and `@media (prefers-color-scheme)`:

* 5 of 12 yield no toolbar colors at all: they consume Firefox's `--lwt-*`
  variables, meaning their colors come from whichever AMO theme the user
  installed alongside. For those, import the AMO theme instead.
* At least 1 (MaterialFox) resolved to the wrong (dark) palette for light
  mode, because the real value depends on Firefox's default stylesheets and
  `:root` attribute state that only the running browser has.
* 18% to 43% of each theme's declarations are layout (hiding tabs, compact
  bars), which has no Android equivalent.

`tools/css_theme_colors.py` ships as an explicitly experimental extractor
that only trusts unconditional `:root` rules and refuses anything else
(attribute-state selectors, `-moz-pref()` media, system colors like
`ActiveCaption`). On the 12 themes it resolves 2: cascade (both modes) and
MaterialFox (light only). Everything else fails loudly rather than guessing.

## Local compile check, build and release (Windows)

CI is the slow path (about 20 minutes to a compile error, 45 to a release). The same steps run on this PC
with `tools/local.sh`, from Git Bash, in the Firefox tree named in `local.conf` (`TAG`, `TREE`, and
`STATE`, mach's SDK/JDK folder; both on C: because F: is full):

```
bash tools/local.sh setup     # once per Firefox tag: shallow clone into TREE, mach bootstrap, first artifact build
bash tools/local.sh compile   # apply KiwiFox to the clean tree, fenix:compileDebugKotlin (-Werror, as CI)
bash tools/local.sh build     # apply, stamp build.json, mach build + fenix:assembleRelease
bash tools/local.sh dev       # quick phone build: release APK for arm64 only, no R8 or release lint, installed
bash tools/local.sh test [P]  # apply, run KiwiFox's unit tests (P: a --tests pattern; first run about 3 min)
bash tools/local.sh install   # adb install -r the arm64 APK (ADB_SERIAL=<ip:port> to pick the phone)
bash tools/local.sh release   # tools/release.sh: GitHub release build-<number> with the three APKs
```

Each step writes `local-<step>.log` in the repo root and prints OK or FAILED with the first errors.
For speed: `compile` uses the debug variant (same sources and -Werror as the release compile, no R8 or
release lint; `KIWI_VARIANT=Release` for the release one); `mach build` runs only when the objdir is new or
was configured for another tag or mozconfig (`tools/mach-common.sh`); Gradle runs with the local build cache
and a 4 GB Kotlin daemon on top of Firefox's own settings (parallel, configuration cache, 7 GB heap).

Measured 2026-12-17 on FIREFOX_162_0_1_RELEASE (12 threads, 24 GB, tree on C:): `setup` 16 min;
first `compile` 7 min 47 s (every module's debug variant), then 16 s when nothing changed; first `build`
9 min. The local APKs carry the same signing certificate as CI's (checked with `apksigner`).
If Gradle fails with "No such host is known" after a network outage, its daemon kept the failed lookup:
stop it (`./mach gradle --stop` through `run-mach.cmd`) and run the step again.
`compile` and `build` reset the tree to upstream before applying, so they always build the repo as it is
on disk (uncommitted changes included). Local APKs are signed with `~/.android/debug.keystore`, the key
CI signs with (secret `SIGNING_KEYSTORE_BASE64`), so they install over a CI build and KiwiUpdater offers
them. `release` refuses a build made with uncommitted changes or from a commit that is not pushed: commit,
push, `build`, then `release`. When CI also builds that push, the newer of the two releases is the one
installed apps take.

## Windows (no WSL) local build

`local_build.sh` needs Linux/macOS. On Windows, Mozilla's plain bootstrapper
refuses Android, but the MozillaBuild one supports Android artifact mode:

1. Extract `MozillaBuildSetup-Latest.exe` with 7-Zip to `F:\mozilla-build`
   (no admin needed; the NSIS installer is just an archive), then create
   `F:\mozilla-build\msys2\tmp`: the installer normally makes it, and without
   it bash prints a warning that breaks mach's mozconfig parser.
2. Clone and inject as in `local_build.sh` (`git clone --depth 1 -b <TAG>`,
   `python inject_theme.py <src> theme/<name>.json app.json`).
3. `run-mach.cmd <script.sh>` runs a bash script inside MozillaBuild with
   `MOZCONFIG`, `MOZBUILD_STATE_PATH` (`STATE` in `local.conf`) and cwd set to the
   tree (`TREE`). `tools/local.sh` wraps it; `tools/mach-*.sh` are the steps it runs there.

Verified 2026-11-04 on FIREFOX_159_0_1_RELEASE + cascade: bootstrap, `mach build`
(artifact mode) and `mach gradle fenix:assembleRelease` succeed (Gradle 21m48s,
12 threads, 24 GB RAM). The `--application-choice` string in `local_build.sh`
matches `python/mozboot/mozboot/bootstrap.py` exactly. Output is three per-ABI
APKs under `objdir-kiwifox/gradle/build/mobile/android/fenix/app/outputs/apk/release/`;
the arm64 one is copied to `kiwifox-<TAG>-<theme>.apk` here (package
`org.mozilla.kiwifox`, Android Debug signature, installs side by side with Firefox).

`inject_theme.py` reads and writes files with `newline=""` so Windows Python
does not turn the upstream LF files into CRLF (that made the diff 2600 lines
instead of 48).

Bootstrap on Windows leaves `build-tools` and `platforms` uninstalled: the
current Google command-line tools replace `sdkmanager` with a wrapper, and
cmd.exe splits package names at the `;`. Install them once by hand from
PowerShell (not cmd or bash):

```
$env:JAVA_HOME = "F:\mozilla-state\jdk\jdk-17.0.20.1+1"
F:\mozilla-state\android-sdk-windows\cmdline-tools\23.0\bin\android.exe sdk install --no-metrics "build-tools;37.0.0" "platforms;android-37.2"
```

(Versions come from `python/mozboot/mozboot/android-packages.txt` in the
Firefox tree; check them when the tag changes.)

## Fast iteration (measured 2026-11-04, 12 threads, 24 GB)

| Step | Time |
|---|---|
| Release build after a Kotlin change (`tools/local.sh build`: R8 + lintVital + package) | 3-6 min |
| Quick phone build after a one-line change (`tools/local.sh dev`, 2026-12-17: apply, Gradle 45 s, install) | 1 min 23 s |
| First debug build (`dev.sh`, one-time: every module's debug variant) | 7 min 54 s |
| Debug build after a one-file change (`dev.sh`) | 33 s |

`tools/local.sh dev` builds the release variant with `-PdisableOptimization` (no R8 shrinking, the switch
Mozilla's CI uses for test builds), `-PbenchmarkTest` (the arm64 APK only) and `-x lintVitalRelease`, and
installs it over the phone's KiwiFox as an update. Its stamp says `"dev": true`, and `tools/local.sh release`
refuses it: releases come from `tools/local.sh build`.

Loop for code changes: edit under `kiwifox-src/`, then

```
bash sync-src.sh                      # copy kiwifox-src + theme JSON over the applied tree
run-mach.cmd F:\kiwifox\dev.sh        # fenix:assembleDebug, installs + launches if adb sees a phone
```

What makes it fast: the Gradle daemon stays alive between runs, the configuration
cache is reused, `org.gradle.caching=true` in `~/.gradle/gradle.properties` caches task
outputs, the debug variant skips R8 and release lint, and `dev.sh` skips `mach build`
(only needed when the mozconfig or GeckoView version changes). The debug APK is a
separate app (`org.mozilla.fenix.debug`), so it sits next to the release KiwiFox.

Pair the phone once with Wireless debugging (Developer options), then
`adb connect <phone-ip>:<port>`; `dev.sh` then installs straight over Wi-Fi instead of
the WebDAV download. There is no true hot reload without Android Studio (Apply Changes /
Compose Live Edit), but theme JSON, imported CSS and catalogue fetches are all runtime
data and need no rebuild at all.

## Catalogue conversion results (FIREFOX_159_0_1_RELEASE, 2026-11-04)

`unit-test.sh` runs `CssThemeExtractorCatalogTest` over local clones of the ten
repositories (`KIWIFOX_CATALOG_DIR`). All ten convert. The extractor assumes
desktop Firefox on Windows with the default theme, falls back per variable to
Firefox's Proton defaults, and corrects unreadable URL text to black or white:

| Theme | Result |
|---|---|
| ArcWTF | own colors: white bar (light), #3F3F3F bar / #2B2B2B field (dark) |
| Cascade (cascadefox) | own colors: #1E2021 bar and field, both modes |
| MaterialFox | own light colors; dark palette unresolvable, light used, text corrected |
| SimpleFox | own dark bar #201E21; field and text from Firefox defaults, text corrected |
| Firefox-UI-Fix, GNOME theme, ShyFox, Mod-Blur, WaveFox, FF-ULTIMA | layout-only: Firefox default colors (what desktop shows with the default theme) |

## Kiwi Browser parity (from screenshots of Kiwi on the user's phone, 2026-11-04)

| Kiwi | KiwiFox | How |
|---|---|---|
| Toolbar at top: Home, address pill, +, tab count, menu | same | Firefox 159 defaults to top toolbar with the "+" shortcut; `kiwiHomeButton` adds Home at the start (`BrowserToolbarMiddleware`), switch under Customize > Toolbar |
| Toolbar, status bar and address field in the Material You green | `theme/kiwi-green.json` | sampled: bar #0C1F18, field #1B3429, text #D2E8DC, accent #92D5AB |
| Settings fully tinted (background, headers, values) | bundled themes only | `apply_kiwifox.py` generates `res/values{,-night}/kiwifox_overlays.xml`, one `KiwiFoxOverlay_<name>` style per bundled theme mapping Material/Fenix XML attrs to the theme roles; `KiwiThemeManager.applyOverlay` applies it in `HomeActivity.setupTheme`; changing the selection recreates the activity. Imported themes have no overlay: Compose UI (toolbar, menu, home) is themed, XML settings keep Firefox colors |
| Top app bar + system bars tinted | all themes | `KiwiThemeManager.applyToActivity` (runtime, after toolbar inflate / onResume / selection) |
| Settings sections Basics / Autofill / Appearance | same titles | `patch_settings_groups` regroups `preferences.xml`; leftovers under "More", then Privacy, Advanced, About |
| Three-dot menu: top-anchored flat list with icon row | not matched | Firefox's menu is a Compose bottom sheet with grouped items; it takes the theme colors but keeps its own layout |
| Section header text in accent green | not matched | Fenix's `PreferenceSectionHeader` uses `colorOnSurface`; changing it would also recolor stock Firefox |
