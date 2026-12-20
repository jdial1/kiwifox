/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.kiwifox

import org.json.JSONArray
import org.json.JSONObject

/**
 * VS Code color themes as KiwiFox themes.
 *
 * A VS Code color theme (`*-color-theme.json`, JSON with comments) styles the editor's workbench with keys
 * such as `editor.background` and `tab.activeBackground`. This file maps those keys onto the keys of a
 * desktop Firefox static theme manifest, which [ThemeConverter] then converts like any other theme:
 * the editor surface becomes the toolbar and new tab page, the title bar or side bar becomes the frame,
 * the input box becomes the address field, the dropdown becomes the menus, and the theme's accent
 * (badge, button, focus or keyword color) colors the icons.
 *
 * An extension (`.vsix`, or its `package.json`) can ship several themes. KiwiFox uses one light and one
 * dark theme from it, for its light and dark modes; with only dark themes, the dark one shows in both modes.
 */
object VsCodeTheme {
    /** One theme an extension contributes: its label, VS Code `uiTheme` (`vs`, `vs-dark`, `hc-black`, `hc-light`) and colors. */
    class Variant(val label: String, val uiTheme: String, val json: JSONObject) {
        val isDark: Boolean get() = uiTheme == "vs-dark" || uiTheme == "hc-black"
    }

    /**
     * Which themes of an extension to use, from a link's fragment: `#light=<label>&dark=<label>`.
     * A value `ext:<publisher>.<name>[/<label>]` takes the theme from another extension (Solarized ships its
     * light and dark themes as two extensions).
     */
    class Selection(val light: String? = null, val dark: String? = null) {
        companion object {
            fun parse(fragment: String?): Selection {
                if (fragment.isNullOrBlank()) return Selection()
                val params = fragment.split('&').mapNotNull {
                    val key = it.substringBefore('=', "")
                    if (key.isEmpty()) null else key to android.net.Uri.decode(it.substringAfter('='))
                }.toMap()
                return Selection(params["light"]?.ifBlank { null }, params["dark"]?.ifBlank { null })
            }
        }
    }

    // ---- reading --------------------------------------------------------------------------------

    /** Parses JSON with comments and trailing commas, as VS Code reads theme files. */
    fun parseJsonc(text: String): JSONObject {
        val clean = stripJsonc(text.removePrefix("﻿"))
        return runCatching { JSONObject(clean) }.getOrElse { throw ThemeImportException("not valid JSON: ${it.message}") }
    }

    @Suppress("CyclomaticComplexMethod", "NestedBlockDepth")
    internal fun stripJsonc(text: String): String {
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c == '"' -> {
                    // Copy the string as it is: "//" and "/*" inside strings are text (URLs, $schema).
                    val start = i
                    i++
                    while (i < text.length && text[i] != '"') {
                        if (text[i] == '\\') i++
                        i++
                    }
                    out.append(text, start, minOf(i + 1, text.length))
                    i++
                }
                c == '/' && text.getOrNull(i + 1) == '/' -> {
                    while (i < text.length && text[i] != '\n') i++
                }
                c == '/' && text.getOrNull(i + 1) == '*' -> {
                    val end = text.indexOf("*/", i + 2)
                    i = if (end < 0) text.length else end + 2
                }
                c == ',' -> {
                    // Drop a trailing comma before } or ].
                    var j = i + 1
                    while (j < text.length) {
                        if (text[j].isWhitespace()) {
                            j++
                        } else if (text.startsWith("//", j)) {
                            j = text.indexOf('\n', j).let { if (it < 0) text.length else it }
                        } else if (text.startsWith("/*", j)) {
                            j = text.indexOf("*/", j + 2).let { if (it < 0) text.length else it + 2 }
                        } else {
                            break
                        }
                    }
                    if (j >= text.length || (text[j] != '}' && text[j] != ']')) out.append(c)
                    i++
                }
                else -> {
                    out.append(c)
                    i++
                }
            }
        }
        return out.toString()
    }

    /** True for a VS Code color theme file: workbench `colors` with dotted keys, or `tokenColors`. */
    fun isColorTheme(json: JSONObject): Boolean {
        if (json.has("theme") || (json.has("light") && json.has("dark"))) return false
        val colors = json.optJSONObject("colors")
        if (colors != null && colors.keys().asSequence().any { '.' in it }) return true
        return json.has("tokenColors")
    }

    /** True for a VS Code extension's `package.json` that contributes color themes. */
    fun isExtensionPackage(json: JSONObject): Boolean =
        (json.optJSONObject("contributes")?.optJSONArray("themes")?.length() ?: 0) > 0

    /**
     * The themes an extension contributes.
     * @param read returns a file of the extension by its path relative to `package.json`, or null.
     */
    fun variants(pkg: JSONObject, read: (String) -> String?): List<Variant> {
        val nls = read("package.nls.json")?.let { runCatching { parseJsonc(it) }.getOrNull() }
        val themes = pkg.optJSONObject("contributes")?.optJSONArray("themes") ?: return emptyList()
        val out = ArrayList<Variant>()
        for (i in 0 until themes.length()) {
            val t = themes.optJSONObject(i) ?: continue
            val path = normalize(t.optString("path"))
            val text = read(path) ?: continue
            val json = runCatching { withIncludes(parseJsonc(text), path, read, 0) }.getOrNull() ?: continue
            val label = localize(t.optString("label").ifBlank { t.optString("id") }, nls)
                .ifBlank { json.optString("name") }.ifBlank { path.substringAfterLast('/').substringBefore('.') }
            val ui = t.optString("uiTheme").ifBlank { if (isDarkTheme(json)) "vs-dark" else "vs" }
            out.add(Variant(label, ui, json))
        }
        return out
    }

    /** The extension's display name, with `%key%` placeholders resolved. */
    fun displayName(pkg: JSONObject, read: (String) -> String?): String {
        val nls = read("package.nls.json")?.let { runCatching { parseJsonc(it) }.getOrNull() }
        return localize(pkg.optString("displayName").ifBlank { pkg.optString("name") }, nls)
    }

    /**
     * The light and the dark theme to use. With [Selection] labels, those themes (matched without case);
     * otherwise the first light and the first dark theme. High-contrast themes are used only when an
     * extension has no other theme of that kind.
     */
    fun pick(variants: List<Variant>, selection: Selection): Pair<Variant?, Variant?> {
        fun byLabel(label: String?) = label?.let { l -> variants.firstOrNull { it.label.equals(l, ignoreCase = true) } }
        fun first(kind: String, hc: String) = variants.firstOrNull { it.uiTheme == kind } ?: variants.firstOrNull { it.uiTheme == hc }
        if (selection.light != null && !selection.light.startsWith("ext:") && byLabel(selection.light) == null) {
            throw ThemeImportException("no theme named '${selection.light}'; this extension has: ${variants.joinToString { it.label }}")
        }
        if (selection.dark != null && !selection.dark.startsWith("ext:") && byLabel(selection.dark) == null) {
            throw ThemeImportException("no theme named '${selection.dark}'; this extension has: ${variants.joinToString { it.label }}")
        }
        val light = byLabel(selection.light) ?: if (selection.light == null) first("vs", "hc-light") else null
        val dark = byLabel(selection.dark) ?: if (selection.dark == null) first("vs-dark", "hc-black") else null
        return light to dark
    }

    // ---- conversion -----------------------------------------------------------------------------

    /**
     * A desktop static theme manifest from a light and/or a dark VS Code theme. With both, the light one is
     * `theme` and the dark one `dark_theme`; with one, it is `theme` and shows in both modes.
     */
    fun toManifest(name: String, light: JSONObject?, dark: JSONObject?): JSONObject {
        val first = light ?: dark ?: throw ThemeImportException("the extension has no color theme")
        val manifest = JSONObject().put("name", name)
        manifest.put("theme", JSONObject().put("colors", firefoxColors(first)))
        if (light != null && dark != null) manifest.put("dark_theme", JSONObject().put("colors", firefoxColors(dark)))
        return manifest
    }

    /** A manifest from one theme file (a `*-color-theme.json` picked or linked on its own). */
    fun toManifest(theme: JSONObject, fallbackName: String): JSONObject =
        toManifest(theme.optString("name").ifBlank { fallbackName }, theme, null)

    /** Desktop Firefox theme colors for one VS Code theme. Every color is opaque. */
    @Suppress("LongMethod")
    internal fun firefoxColors(theme: JSONObject): JSONObject {
        val colors = theme.optJSONObject("colors") ?: JSONObject()
        val dark = isDarkTheme(theme)
        fun raw(vararg keys: String): Rgba? {
            for (k in keys) {
                val v = colors.optString(k).trim()
                if (v.isEmpty()) continue
                val c = runCatching { ThemeConverter.parseColor(k, v) }.getOrNull() ?: continue
                if (c.a > 0.02) return c
            }
            return null
        }
        fun on(base: Rgba, vararg keys: String): Rgba? = raw(*keys)?.over(base)

        val editor = raw("editor.background")?.over(if (dark) DARK_EDITOR else LIGHT_EDITOR) ?: if (dark) DARK_EDITOR else LIGHT_EDITOR
        val text = on(editor, "editor.foreground", "foreground") ?: if (dark) DARK_TEXT else LIGHT_TEXT
        val frame = on(editor, "titleBar.activeBackground", "editorGroupHeader.tabsBackground", "sideBar.background", "activityBar.background")
            ?: editor
        val frameText = on(frame, "titleBar.activeForeground", "sideBarTitle.foreground", "sideBar.foreground", "foreground") ?: text
        val bar = on(editor, "tab.activeBackground") ?: editor
        val barText = on(bar, "tab.activeForeground", "editor.foreground", "foreground") ?: text
        val field = on(bar, "input.background", "editorWidget.background", "dropdown.background") ?: bar
        val fieldText = on(field, "input.foreground", "editor.foreground", "foreground") ?: text
        val popup = on(editor, "dropdown.background", "menu.background", "editorSuggestWidget.background", "editorWidget.background")
            ?: field
        val popupText = on(popup, "dropdown.foreground", "menu.foreground", "editorSuggestWidget.foreground", "foreground") ?: text
        val highlight = on(popup, "list.activeSelectionBackground", "menu.selectionBackground", "list.hoverBackground", "editor.selectionBackground")
        val highlightText = on(highlight ?: popup, "list.activeSelectionForeground", "menu.selectionForeground") ?: popupText
        val card = on(editor, "editorWidget.background", "sideBar.background", "input.background") ?: field
        val accent = accent(theme, colors, editor)

        val out = JSONObject()
        fun put(key: String, c: Rgba?) { if (c != null) out.put(key, c.hex()) }
        put("frame", frame)
        put("tab_background_text", frameText)
        put("toolbar", bar)
        put("toolbar_text", barText)
        put("tab_selected", bar)
        put("tab_text", barText)
        put("tab_line", accent)
        put("toolbar_field", field)
        put("toolbar_field_text", fieldText)
        put("toolbar_field_focus", field)
        put("toolbar_field_text_focus", fieldText)
        put("toolbar_field_border", on(bar, "input.border") ?: field)
        put("toolbar_field_border_focus", accent)
        put("popup", popup)
        put("popup_text", popupText)
        put("popup_border", on(popup, "dropdown.border", "menu.border", "editorWidget.border", "widget.border") ?: popup)
        put("popup_highlight", highlight)
        put("popup_highlight_text", highlightText)
        put("ntp_background", editor)
        put("ntp_text", text)
        put("ntp_card_background", card)
        put("icons", accent)
        put("icons_attention", accent)
        return out
    }

    /**
     * The colors of code in a theme, by [KiwiTheme.SYNTAX_TOKENS] kind: the editor's background, text and
     * cursor, and the token colors of comments, keywords, strings and so on. Opaque ARGB.
     */
    fun syntaxColors(theme: JSONObject): Map<String, Int> {
        val colors = theme.optJSONObject("colors") ?: JSONObject()
        val dark = isDarkTheme(theme)
        fun raw(k: String) = colors.optString(k).takeIf { it.isNotBlank() }?.let { runCatching { ThemeConverter.parseColor(k, it) }.getOrNull() }
        val editor = raw("editor.background")?.over(if (dark) DARK_EDITOR else LIGHT_EDITOR) ?: if (dark) DARK_EDITOR else LIGHT_EDITOR
        val text = raw("editor.foreground")?.over(editor) ?: raw("foreground")?.over(editor) ?: if (dark) DARK_TEXT else LIGHT_TEXT
        fun token(vararg scopes: String) = scopes.firstNotNullOfOrNull { tokenColor(theme, it, exact = true) }
            ?: scopes.firstNotNullOfOrNull { tokenColor(theme, it, exact = false) }
        fun style(vararg scopes: String) = scopes.firstNotNullOfOrNull { tokenStyle(theme, it, exact = true) }
            ?: scopes.firstNotNullOfOrNull { tokenStyle(theme, it, exact = false) }
        val out = LinkedHashMap<String, Rgba>()
        out["background"] = editor
        out["text"] = text
        val scopes = linkedMapOf(
            "comment" to arrayOf("comment"),
            "keyword" to arrayOf("keyword", "storage", "keyword.control"),
            "string" to arrayOf("string", "string.quoted"),
            "number" to arrayOf("constant.numeric", "constant"),
            "function" to arrayOf("entity.name.function", "support.function", "meta.function-call"),
            "type" to arrayOf("entity.name.type", "entity.name.class", "support.type", "support.class", "storage.type"),
            "variable" to arrayOf("variable", "variable.other"),
            "operator" to arrayOf("keyword.operator"),
        )
        for ((kind, s) in scopes) token(*s)?.let { out[kind] = it }
        (raw("editorCursor.foreground")?.over(editor) ?: accent(theme, colors, editor))?.let { out["cursor"] = it }
        val result = LinkedHashMap(out.mapValues { it.value.over(editor).argb() })
        // Bold and italic tokens (VS Code's fontStyle), as "<kind>.style" flags: STYLE_BOLD, STYLE_ITALIC.
        for ((kind, s) in scopes) style(*s)?.takeIf { it != 0 }?.let { result["$kind$STYLE_SUFFIX"] = it }
        return result
    }

    const val STYLE_SUFFIX = ".style"
    const val STYLE_BOLD = 1
    const val STYLE_ITALIC = 2

    /** The fontStyle flags of the first rule for [scope] that sets one ("italic", "bold", "" for none). */
    private fun tokenStyle(theme: JSONObject, scope: String, exact: Boolean): Int? {
        val rules = theme.optJSONArray("tokenColors") ?: return null
        for (i in 0 until rules.length()) {
            val rule = rules.optJSONObject(i) ?: continue
            val s = rule.opt("scope")
            val scopes: List<String> = if (s is String) {
                s.split(',').map { it.trim() }
            } else if (s is JSONArray) {
                (0 until s.length()).map { s.optString(it).trim() }
            } else {
                emptyList()
            }
            if (scopes.map { it.substringAfterLast(' ') }.none { it == scope || (!exact && it.startsWith("$scope.")) }) continue
            val settings = rule.optJSONObject("settings") ?: continue
            if (!settings.has("fontStyle")) continue
            val words = settings.optString("fontStyle").lowercase().split(' ')
            return (if ("bold" in words) STYLE_BOLD else 0) or (if ("italic" in words) STYLE_ITALIC else 0)
        }
        return null
    }

    /**
     * The color a theme is known by: the first saturated one of its badge, button, focus and link colors,
     * else its keyword, function or string syntax color. Gray theme accents are skipped.
     */
    internal fun accent(theme: JSONObject, colors: JSONObject, editor: Rgba): Rgba? {
        val keys = listOf(
            "activityBarBadge.background", "button.background", "focusBorder", "textLink.foreground",
            "tab.activeBorderTop", "progressBar.background", "statusBarItem.remoteBackground",
        )
        val candidates = keys.mapNotNull { k ->
            colors.optString(k).takeIf { it.isNotBlank() }?.let { runCatching { ThemeConverter.parseColor(k, it) }.getOrNull() }
        }.filter { it.a > 0.5 }.map { it.over(editor) } + listOf("keyword", "storage", "entity.name.function", "string")
            .mapNotNull { tokenColor(theme, it, exact = false) }
        return candidates.firstOrNull { saturation(it) >= MIN_ACCENT_SATURATION && contrast(it, editor) >= MIN_ACCENT_CONTRAST }
            ?: candidates.firstOrNull { saturation(it) >= MIN_ACCENT_SATURATION }
    }

    /**
     * The foreground of the first token rule with the scope [scope] ([exact]) or a scope under it. A selector's
     * last part counts (`source.js keyword` is `keyword`).
     */
    private fun tokenColor(theme: JSONObject, scope: String, exact: Boolean): Rgba? {
        val rules = theme.optJSONArray("tokenColors") ?: return null
        for (i in 0 until rules.length()) {
            val rule = rules.optJSONObject(i) ?: continue
            val s = rule.opt("scope")
            val scopes: List<String> = if (s is String) {
                s.split(',').map { it.trim() }
            } else if (s is JSONArray) {
                (0 until s.length()).map { s.optString(it).trim() }
            } else {
                emptyList()
            }
            val last = scopes.map { it.substringAfterLast(' ') }
            if (last.none { it == scope || (!exact && it.startsWith("$scope.")) }) continue
            val fg = rule.optJSONObject("settings")?.optString("foreground")?.takeIf { it.isNotBlank() } ?: continue
            return runCatching { ThemeConverter.parseColor(scope, fg).opaque() }.getOrNull() ?: continue
        }
        return null
    }

    /** VS Code's `type` key, else the brightness of the editor background. */
    fun isDarkTheme(theme: JSONObject): Boolean {
        when (theme.optString("type").lowercase()) {
            "dark", "hc", "hc-black", "hcdark" -> return true
            "light", "hc-light", "hclight" -> return false
        }
        val bg = theme.optJSONObject("colors")?.optString("editor.background")?.takeIf { it.isNotBlank() } ?: return true
        val c = runCatching { ThemeConverter.parseColor("editor.background", bg) }.getOrNull() ?: return true
        return c.luminance() < DARK_LUMINANCE
    }

    // ---- helpers --------------------------------------------------------------------------------

    /** Merges a theme's `include` (a base theme file) under it: the theme's own colors and rules win. */
    private fun withIncludes(theme: JSONObject, path: String, read: (String) -> String?, depth: Int): JSONObject {
        val include = theme.optString("include").ifBlank { return theme }
        if (depth >= MAX_INCLUDE_DEPTH) return theme
        val basePath = normalize(path.substringBeforeLast('/', "").let { if (it.isEmpty()) include else "$it/$include" })
        val baseText = read(basePath) ?: return theme
        val base = withIncludes(parseJsonc(baseText), basePath, read, depth + 1)
        val colors = base.optJSONObject("colors") ?: JSONObject()
        theme.optJSONObject("colors")?.let { own -> own.keys().forEach { colors.put(it, own.get(it)) } }
        val tokens = JSONArray()
        base.optJSONArray("tokenColors")?.let { for (i in 0 until it.length()) tokens.put(it.get(i)) }
        theme.optJSONArray("tokenColors")?.let { for (i in 0 until it.length()) tokens.put(it.get(i)) }
        val merged = JSONObject(theme.toString())
        merged.put("colors", colors)
        merged.put("tokenColors", tokens)
        if (!merged.has("type") && base.has("type")) merged.put("type", base.get("type"))
        merged.remove("include")
        return merged
    }

    /** `./themes/../a.json` -> `a.json`. */
    internal fun normalize(path: String): String {
        val parts = ArrayList<String>()
        for (p in path.replace('\\', '/').split('/')) {
            when (p) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                else -> parts.add(p)
            }
        }
        return parts.joinToString("/")
    }

    private fun localize(value: String, nls: JSONObject?): String {
        val m = Regex("^%(.+)%$").matchEntire(value.trim()) ?: return value
        val entry = nls?.opt(m.groupValues[1])
        return when (entry) {
            is String -> entry
            is JSONObject -> entry.optString("message")
            else -> ""
        }
    }

    private fun saturation(c: Rgba): Double {
        val max = maxOf(c.r, c.g, c.b)
        val min = minOf(c.r, c.g, c.b)
        return if (max == 0) 0.0 else (max - min).toDouble() / max
    }

    private fun contrast(a: Rgba, b: Rgba): Double {
        val la = a.luminance()
        val lb = b.luminance()
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    // VS Code's own defaults where a theme leaves the editor colors unset.
    private val DARK_EDITOR = Rgba(0x1E, 0x1E, 0x1E)
    private val LIGHT_EDITOR = Rgba(0xFF, 0xFF, 0xFF)
    private val DARK_TEXT = Rgba(0xD4, 0xD4, 0xD4)
    private val LIGHT_TEXT = Rgba(0x00, 0x00, 0x00)
    private const val DARK_LUMINANCE = 0.18
    private const val MIN_ACCENT_SATURATION = 0.3
    private const val MIN_ACCENT_CONTRAST = 2.0
    private const val MAX_INCLUDE_DEPTH = 4
}
