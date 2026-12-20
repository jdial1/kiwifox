/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.kiwifox

/**
 * The most popular r/FirefoxCSS themes, by GitHub stars on 2026-11-04, pointing straight at
 * their repositories. Reddit is deliberately not crawled (its bot check blocks app traffic);
 * these links are fixed here and refreshed with the pipeline.
 *
 * All of them are userChrome.css themes. Only those whose toolbar colors are literal `:root`
 * values convert; the others take their colors from an AMO theme or browser state and the
 * importer says so when "Add" is pressed.
 */
object ThemeCatalog {
    /**
     * @property repoUrl The link the importer resolves (a GitHub repository or an AMO page); also the row's key.
     * @property stars GitHub stars, for userChrome.css themes.
     * @property users Average daily users on addons.mozilla.org, for AMO themes.
     * @property downloads Downloads on open-vsx.org, for VS Code themes.
     */
    @Volatile private var previewCache: Map<String, KiwiTheme>? = null

    /**
     * Toolbar previews of the entries before they are installed: their colors and style as the importer
     * converts them, by link (assets/kiwifox/catalog-previews.json, written by `tools/local.sh previews`).
     * Header artwork is not included. Empty when the file is missing.
     */
    fun previews(context: android.content.Context): Map<String, KiwiTheme> {
        previewCache?.let { return it }
        val map = runCatching {
            val json = org.json.JSONObject(
                context.assets.open("kiwifox/catalog-previews.json").bufferedReader().use { it.readText() },
            )
            json.keys().asSequence().mapNotNull { url ->
                runCatching { url to KiwiTheme.fromJson("preview-$url", json.getJSONObject(url).toString(), true, url) }.getOrNull()
            }.toMap()
        }.getOrDefault(emptyMap())
        previewCache = map
        return map
    }

    class Entry(
        val name: String,
        val author: String,
        val repoUrl: String,
        val description: String,
        val stars: Int = 0,
        val users: Int = 0,
        val downloads: Int = 0,
    )

    /**
     * Popular addons.mozilla.org static themes that convert completely (no images, readable URL
     * text, visible address field) and look distinct from each other and from the bundled themes.
     * Picked 2026-11-10 from the 100 most-used AMO themes by `tools/amo_survey.py` and
     * `tools/pick_distinct.py` (CIE dE >= 25 on bar and field colors, in order of daily users).
     * Mozilla's Nova and Profiles themes rank higher but are near-stock tints or image-based.
     * These have no separate dark palette, so they look the same in dark mode, as on desktop.
     */
    /**
     * Popular addons.mozilla.org themes whose look is artwork: header images, animated images (APNG, GIF)
     * and window-wide gradients, drawn across the status bar and toolbar as desktop draws them across the
     * tab strip and toolbar. Rendered and compared with desktop Firefox 159 on 2026-11-11.
     */
    val AMO_IMAGE_ENTRIES: List<Entry> = listOf(
        Entry("Ash", "Firefox", "https://addons.mozilla.org/en-US/firefox/addon/nova-ash/", "Firefox's Nova theme: a soft window-wide gradient", users = 319372),
        Entry("Dark space", "Nicothin", "https://addons.mozilla.org/en-US/firefox/addon/nicothin-space/", "Animated starfield (GIF)", users = 98209),
        Entry("Spirited Away (Animated)", "Max", "https://addons.mozilla.org/en-US/firefox/addon/spirited-away-animated/", "Animated Haku over a teal sky (APNG)", users = 28373),
        Entry("Praise the sun (animated)", "anon", "https://addons.mozilla.org/en-US/firefox/addon/praisethesun/", "Animated knights at both ends of the bar (APNG)", users = 29830),
        Entry("Nyan Cat (Animated)", "Jnue", "https://addons.mozilla.org/en-US/firefox/addon/nyan-cat-animated/", "Nyan Cat and rainbow over a starfield", users = 27450),
        Entry("Blue Nebula Space Theme", "eartharoid", "https://addons.mozilla.org/en-US/firefox/addon/blue-nebula-space-theme/", "Nebula photo across the whole header", users = 16351),
    )

    val AMO_ENTRIES: List<Entry> = listOf(
        Entry("Activist – Balanced", "Firefox", "https://addons.mozilla.org/en-US/firefox/addon/activist-balanced_/", "Mid blue bar, white address field", users = 316320),
        Entry("Visionary – Balanced", "Firefox", "https://addons.mozilla.org/en-US/firefox/addon/visionary-balanced/", "Fresh green bar, mint-white field", users = 196904),
        Entry("Expressionist – Balanced", "Firefox", "https://addons.mozilla.org/en-US/firefox/addon/expressionist-balanced/", "Butter yellow bar, cream field", users = 103127),
        Entry("Innovator – Balanced", "Firefox", "https://addons.mozilla.org/en-US/firefox/addon/innovator-balanced/", "Soft peach bar and field", users = 86019),
        Entry("Playmaker – Balanced", "Firefox", "https://addons.mozilla.org/en-US/firefox/addon/playmaker-balanced/", "Coral red bar, blush field", users = 81906),
        Entry("Dreamer – Bold", "Firefox", "https://addons.mozilla.org/en-US/firefox/addon/dreamer-bold/", "Deep purple, white text", users = 54865),
        Entry("Cheers – Soft", "Firefox", "https://addons.mozilla.org/en-US/firefox/addon/cheers-soft/", "Pale gold bar, saffron field", users = 45848),
        Entry("Visionary – Bold", "Firefox", "https://addons.mozilla.org/en-US/firefox/addon/visionary-bold/", "Forest green, white text", users = 37011),
        Entry("Playmaker – Bold", "Firefox", "https://addons.mozilla.org/en-US/firefox/addon/playmaker-bold/", "Maroon, white text", users = 27452),
        Entry("Cheers – Bold", "Firefox", "https://addons.mozilla.org/en-US/firefox/addon/cheers-bold/", "Charcoal with gold text", users = 21395),
    )

    /**
     * Popular VS Code color themes, by Open VSX downloads on 2026-12-19, plus a few distinctive ones
     * (Rose Pine, Kanagawa, Everforest, Shades of Purple). Each link downloads the extension's `.vsix` from
     * Open VSX; the fragment picks its light and dark theme ([VsCodeTheme.Selection]).
     */
    val VS_CODE_ENTRIES: List<Entry> = listOf(
        Entry("Tokyo Night", "enkia", "https://open-vsx.org/extension/enkia/tokyo-night#light=Tokyo%20Night%20Light&dark=Tokyo%20Night", "Moody dark blue; Tokyo Night Light in light mode", downloads = 185062),
        Entry("Gruvbox", "jdinhlife", "https://open-vsx.org/extension/jdinhlife/gruvbox#light=Gruvbox%20Light%20Medium&dark=Gruvbox%20Dark%20Medium", "Warm retro browns and yellows, light and dark", downloads = 283806),
        Entry("Gruvbox Material", "sainnhe", "https://open-vsx.org/extension/sainnhe/gruvbox-material", "Softer Gruvbox with muted contrast, light and dark", downloads = 55356),
        Entry("Nord", "arcticicestudio", "https://open-vsx.org/extension/arcticicestudio/nord-visual-studio-code", "Clean north-bluish palette, low clutter", downloads = 77583),
        Entry("Night Owl", "sdras", "https://open-vsx.org/extension/sdras/night-owl#light=Night%20Owl%20Light&dark=Night%20Owl", "Dark blue slate; Night Owl Light in light mode", downloads = 92261),
        Entry("Dracula", "dracula-theme", "https://open-vsx.org/extension/dracula-theme/theme-dracula", "Iconic purple and pink dark theme", downloads = 488722),
        Entry("One Dark Pro", "zhuangtongfa", "https://open-vsx.org/extension/zhuangtongfa/material-theme", "Atom's balanced dark gray with punchy colors", downloads = 1159366),
        Entry("Monokai", "VS Code", "https://open-vsx.org/extension/vscode/theme-monokai", "The classic saturated dark theme", downloads = 333098),
        Entry("Monokai Pro", "monokai", "https://open-vsx.org/extension/monokai/theme-monokai-pro-vscode#light=Monokai%20Pro%20Light&dark=Monokai%20Pro", "Monokai refined; Monokai Pro Light in light mode (paid license in VS Code)", downloads = 380474),
        Entry("Ayu", "teabyii", "https://open-vsx.org/extension/teabyii/ayu#light=Ayu%20Light&dark=Ayu%20Dark", "Bright accents on near-black; Ayu Light in light mode", downloads = 287776),
        Entry("Ayu Mirage", "teabyii", "https://open-vsx.org/extension/teabyii/ayu#light=Ayu%20Light&dark=Ayu%20Mirage", "Ayu's softer blue-gray dark", downloads = 287776),
        Entry("GitHub", "GitHub", "https://open-vsx.org/extension/GitHub/github-vscode-theme#light=GitHub%20Light%20Default&dark=GitHub%20Dark%20Default", "GitHub's own light and dark", downloads = 533034),
        Entry("GitHub Colorblind", "GitHub", "https://open-vsx.org/extension/GitHub/github-vscode-theme#light=GitHub%20Light%20Colorblind%20(Beta)&dark=GitHub%20Dark%20Colorblind%20(Beta)", "GitHub colors tuned for color blindness", downloads = 533034),
        Entry("Solarized", "VS Code", "https://open-vsx.org/extension/vscode/theme-solarized-dark#light=ext:vscode.theme-solarized-light", "The long-running light and dark contrast pair", downloads = 328475),
        Entry("SynthWave '84", "RobbOwen", "https://open-vsx.org/extension/RobbOwen/synthwave-vscode", "Neon retro purple and pink", downloads = 65105),
        Entry("Cobalt2", "wesbos", "https://open-vsx.org/extension/wesbos/theme-cobalt2", "Deep navy with bright yellow accents", downloads = 47567),
        Entry("Rosé Pine", "mvllow", "https://open-vsx.org/extension/mvllow/rose-pine#light=Ros%C3%A9%20Pine%20Dawn&dark=Ros%C3%A9%20Pine", "Soho vibes: muted pine and rose; Dawn in light mode", downloads = 113838),
        Entry("Kanagawa", "metaphore", "https://open-vsx.org/extension/metaphore/kanagawa-vscode-color-theme#light=Kanagawa%20Lotus&dark=Kanagawa%20Wave", "Inspired by Hokusai's Great Wave; Lotus in light mode", downloads = 20398),
        Entry("Everforest", "sainnhe", "https://open-vsx.org/extension/sainnhe/everforest", "Calm forest greens, light and dark", downloads = 22436),
        Entry("Shades of Purple", "ahmadawais", "https://open-vsx.org/extension/ahmadawais/shades-of-purple", "Bold purple with bright yellow and pink", downloads = 75644),
    )

    val ENTRIES: List<Entry> = listOf(
        Entry("Firefox-UI-Fix (Lepton)", "black7375", "https://github.com/black7375/Firefox-UI-Fix", "Respects Proton UI and aims to improve it", 5925),
        Entry("Firefox GNOME theme", "rafaelmardojai", "https://github.com/rafaelmardojai/firefox-gnome-theme", "A GNOME theme for Firefox", 3929),
        Entry("ShyFox", "Naezr", "https://github.com/Naezr/ShyFox", "Hides the entire browser interface in the window border", 2123),
        Entry("MaterialFox", "muckSponge", "https://github.com/muckSponge/MaterialFox", "A Material Design-inspired userChrome.css theme", 1957),
        Entry("SimpleFox", "migueravila", "https://github.com/migueravila/simplefox", "Minimalist and keyboard centered", 1861),
        Entry("Firefox-Mod-Blur", "datguypiko", "https://github.com/datguypiko/Firefox-Mod-Blur", "Dark theme, more compact, modular, blur", 1758),
        Entry("ArcWTF", "KiKaraage", "https://github.com/KiKaraage/ArcWTF", "Brings the Arc Browser look to Firefox", 1717),
        Entry("Cascade", "cascadefox", "https://github.com/cascadefox/cascade", "A responsive one-line CSS theme", 1604),
        Entry("WaveFox", "QNetITQ", "https://github.com/QNetITQ/WaveFox", "CSS theme for manual customization", 1254),
        Entry("FF-ULTIMA", "soulhotel", "https://github.com/soulhotel/FF-ULTIMA", "The Firefox theme with too many options", 1247),
    )
}
