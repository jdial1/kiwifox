/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.kiwifox

/**
 * The toolbar icons a userChrome.css theme draws: the `list-style-image` (or mask / background image) it
 * puts on desktop's toolbar buttons (`#back-button`, `#reload-button`, `#PanelUI-menu-button` ...), mapped to
 * the Firefox for Android toolbar icon that does the same job. Only rules that hold in the default state
 * count (no `[starred]`, `:hover`, `[disabled]`, ...); `var()` is resolved from the theme's `:root`.
 *
 * The URLs come back as written, except that [CssBundler] has made relative files repository paths
 * (`repo:theme/icons/back.svg`). Firefox's own icons (`chrome://`, `moz-icon:`) are skipped: Android
 * keeps its own for those.
 */
object CssIconExtractor {
    /** KiwiFox icon key -> desktop button ids that carry it. */
    val BUTTONS: Map<String, List<String>> = linkedMapOf(
        "back" to listOf("back-button"),
        "forward" to listOf("forward-button"),
        "reload" to listOf("reload-button"),
        "stop" to listOf("stop-button"),
        "home" to listOf("home-button"),
        "menu" to listOf("PanelUI-menu-button"),
        "newtab" to listOf("new-tab-button", "tabs-newtab-button"),
        "bookmark" to listOf("star-button"),
        "reader" to listOf("reader-mode-button"),
        "translate" to listOf("translations-button"),
        "shield" to listOf("tracking-protection-icon", "tracking-protection-icon-box"),
    )

    /** Firefox for Android toolbar icon (drawable resource name) -> KiwiFox icon key. */
    val RESOURCES: Map<String, String> = mapOf(
        "mozac_ic_back_24" to "back",
        "mozac_ic_forward_24" to "forward",
        "mozac_ic_arrow_clockwise_24" to "reload",
        "mozac_ic_cross_24" to "stop",
        "mozac_ic_home_24" to "home",
        "mozac_ic_more_vertical_round_24" to "menu",
        "mozac_ic_ellipsis_vertical_24" to "menu",
        "mozac_ic_hamburger_24" to "menu",
        "mozac_ic_plus_24" to "newtab",
        "mozac_ic_bookmark_24" to "bookmark",
        "mozac_ic_bookmark_fill_24" to "bookmark",
        "mozac_ic_reader_view_24" to "reader",
        "mozac_ic_translate_24" to "translate",
        "mozac_ic_shield_checkmark_24" to "shield",
    )

    /** Human names for import notes. */
    val LABELS: Map<String, String> = mapOf(
        "back" to "back", "forward" to "forward", "reload" to "reload", "stop" to "stop", "home" to "home",
        "menu" to "menu", "newtab" to "new tab", "bookmark" to "bookmark", "reader" to "reader view",
        "translate" to "translate", "shield" to "tracking protection",
    )

    private val ID_TO_KEY: Map<String, String> =
        BUTTONS.flatMap { (key, ids) -> ids.map { it.lowercase() to key } }.toMap()

    /** Elements inside a toolbar button that hold its icon on desktop. */
    private val ICON_PARTS = setOf(".toolbarbutton-icon", "image", ".toolbarbutton-badge-stack", "toolbarbutton-icon")

    /** Icon properties, most specific to the job first. */
    private val PROPERTIES = listOf("list-style-image", "mask-image", "-webkit-mask-image", "mask", "background-image", "background", "content")

    private class Decl(val value: String, val important: Boolean, val specificity: Int)

    /** Icon key -> URL (`data:`, `repo:path`, or `https:`). */
    fun extract(css: String): Map<String, String> {
        val found = HashMap<String, HashMap<String, Decl>>()
        walk(CssThemeExtractor.stripComments(css), found, emptyList())
        if (found.isEmpty()) return emptyMap()
        val vars = CssThemeExtractor.collect(css, "light")
        val out = LinkedHashMap<String, String>()
        for (key in BUTTONS.keys) {
            val decls = found[key] ?: continue
            for (prop in PROPERTIES) {
                val raw = decls[prop]?.value ?: continue
                val url = firstUrl(CssStyleExtractor.resolveVars(raw, vars)) ?: continue
                if (usable(url)) {
                    out[key] = url
                    break
                }
            }
        }
        return out
    }

    private fun usable(url: String): Boolean {
        val lower = url.lowercase()
        return lower.startsWith("data:image/") || lower.startsWith("repo:") || lower.startsWith("https://")
    }

    /** The first `url(...)` in a value, without quotes. */
    internal fun firstUrl(value: String): String? {
        val start = Regex("""url\(\s*""", RegexOption.IGNORE_CASE).find(value) ?: return null
        var i = start.range.last + 1
        if (i >= value.length) return null
        val quote = value[i]
        val text = if (quote == '"' || quote == '\'') {
            val end = value.indexOf(quote, i + 1)
            if (end < 0) return null
            value.substring(i + 1, end)
        } else {
            val end = value.indexOf(')', i)
            if (end < 0) return null
            value.substring(i, end).trim()
        }
        return text.takeIf { it.isNotBlank() }
    }

    private fun walk(css: String, found: MutableMap<String, HashMap<String, Decl>>, parents: List<String>) {
        for (rule in CssThemeExtractor.splitRules(css)) {
            val prelude = rule.prelude.trim()
            val body = rule.body ?: continue
            if (prelude.startsWith("@")) {
                val lower = prelude.lowercase()
                if (lower.contains("-moz-pref") || lower.contains("-moz-bool-pref")) continue
                if (lower.startsWith("@media") && CssThemeExtractor.mediaMatches(prelude, "light") != true) continue
                if (lower.startsWith("@-moz-document") || lower.startsWith("@keyframes") || lower.startsWith("@font-face")) continue
                if (parents.isEmpty()) walk(body, found, parents) else styleRule(parents, body, found)
                continue
            }
            val own = CssThemeExtractor.splitTopLevel(prelude, ',').map { it.trim() }.filter { it.isNotEmpty() }
            val selectors = if (parents.isEmpty()) {
                own
            } else {
                parents.flatMap { parent -> own.map { if ('&' in it) it.replace("&", parent) else "$parent $it" } }
            }
            styleRule(selectors, body, found)
        }
    }

    private fun styleRule(selectors: List<String>, body: String, found: MutableMap<String, HashMap<String, Decl>>) {
        val declarations: List<Pair<String, String>>
        if ('{' in body) {
            val pieces = CssThemeExtractor.splitRules(body + ";")
            declarations = pieces.filter { it.body == null }.flatMap { CssThemeExtractor.declarations(it.prelude) }
            val nested = pieces.filter { it.body != null }.joinToString("\n") { "${it.prelude} {${it.body}}" }
            walk(nested, found, selectors)
        } else {
            declarations = CssThemeExtractor.declarations(body)
        }
        val targets = selectors.mapNotNull { sel -> buttonOf(sel)?.let { it to CssStyleExtractor.specificity(sel) } }
        if (targets.isEmpty()) return
        for ((rawName, rawValue) in declarations) {
            val name = rawName.trim().lowercase()
            if (name !in PROPERTIES) continue
            var value = rawValue.trim()
            val important = value.endsWith("!important")
            if (important) value = value.removeSuffix("!important").trim()
            for ((key, spec) in targets) {
                val decls = found.getOrPut(key) { HashMap() }
                val previous = decls[name]
                if (previous != null) {
                    if (previous.important && !important) continue
                    if (previous.important == important && previous.specificity > spec) continue
                }
                decls[name] = Decl(value, important, spec)
            }
        }
    }

    /** The icon key a selector styles: a toolbar button, or the icon element inside one; null otherwise. */
    @Suppress("ReturnCount")
    internal fun buttonOf(selector: String): String? {
        var s = selector
        while (true) {
            val next = s.replace(Regex(""":not\([^()]*(\([^()]*\))?[^()]*\)"""), "")
            if (next == s) break
            s = next
        }
        // States (starred, open, disabled, hover), right-to-left variants and pseudo-elements do not apply.
        if ('[' in s || '(' in s || "::" in s) return null
        if (Regex(""":(?!root\b)[\w-]+""").containsMatchIn(s)) return null
        val compounds = s.trim().split(Regex("""\s*[>+~]\s*|\s+""")).filter { it.isNotEmpty() }
        val last = compounds.lastOrNull() ?: return null
        fun keyIn(compound: String): String? =
            Regex("""#([\w-]+)""").findAll(compound).firstNotNullOfOrNull { ID_TO_KEY[it.groupValues[1].lowercase()] }
        keyIn(last)?.let { return it }
        val part = last.lowercase().replace(Regex("""^[\w-]+(?=\.)"""), "")
        if (part !in ICON_PARTS && last.lowercase() !in ICON_PARTS) return null
        return compounds.dropLast(1).asReversed().firstNotNullOfOrNull(::keyIn)
    }
}
