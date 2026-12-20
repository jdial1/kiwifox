/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.kiwifox

import android.net.Uri
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipInputStream

@RunWith(RobolectricTestRunner::class)
class VsCodeThemeTest {

    @Test
    fun `JSON with comments keeps slashes inside strings`() {
        val text = """
            // a theme
            {
              "${'$'}schema": "vscode://schemas/color-theme", /* the schema */
              "name": "Test // not a comment",
              "colors": { "editor.background": "#112233", }, // trailing comma
              "tokenColors": [ { "scope": "keyword", "settings": { "foreground": "#ff79c6" } }, ],
            }
        """.trimIndent()
        val json = VsCodeTheme.parseJsonc(text)
        assertEquals("vscode://schemas/color-theme", json.getString("\$schema"))
        assertEquals("Test // not a comment", json.getString("name"))
        assertTrue(VsCodeTheme.isColorTheme(json))
    }

    @Test
    fun `a theme maps editor, input and accent colors`() {
        val theme = JSONObject(
            """{"type":"dark","colors":{"editor.background":"#282A36","editor.foreground":"#F8F8F2",
               "input.background":"#21222C","activityBarBadge.background":"#FF79C6","button.background":"#44475A",
               "list.activeSelectionBackground":"#44475A80","dropdown.background":"#343746"}}""",
        )
        val colors = VsCodeTheme.firefoxColors(theme)
        assertEquals("#282A36", colors.getString("toolbar").uppercase())
        assertEquals("#282A36", colors.getString("ntp_background").uppercase())
        assertEquals("#21222C", colors.getString("toolbar_field").uppercase())
        assertEquals("#FF79C6", colors.getString("icons").uppercase())
        assertEquals("#343746", colors.getString("popup").uppercase())
        // 50% selection over the dropdown, made opaque.
        assertEquals(7, colors.getString("popup_highlight").length)
        val converted = ThemeConverter.convert(VsCodeTheme.toManifest(theme, "Test"), "Test")
        assertTrue(converted.theme.dark.isNotEmpty())
    }

    @Test
    fun `syntax colors come from token rules`() {
        val theme = JSONObject(
            """{"colors":{"editor.background":"#282A36","editor.foreground":"#F8F8F2","editorCursor.foreground":"#F8F8F0"},
               "tokenColors":[{"scope":"comment","settings":{"foreground":"#6272A4","fontStyle":"italic"}},
                              {"scope":"entity.name.type","settings":{"fontStyle":"bold italic"}},
                              {"scope":"entity.name.function","settings":{"fontStyle":""}},
                              {"scope":["keyword.operator","keyword"],"settings":{"foreground":"#FF79C6"}},
                              {"scope":"source.js string.quoted","settings":{"foreground":"#F1FA8C"}},
                              {"scope":"entity.name.function","settings":{"foreground":"#50FA7B"}}]}""",
        )
        val s = VsCodeTheme.syntaxColors(theme).mapValues { KiwiTheme.toHex(it.value) }
        assertEquals("#282A36", s["background"])
        assertEquals("#6272A4", s["comment"])
        assertEquals("#FF79C6", s["keyword"])
        assertEquals("#F1FA8C", s["string"])
        assertEquals("#50FA7B", s["function"])
        assertEquals("#F8F8F0", s["cursor"])
        // Bold and italic: flags by kind; an empty fontStyle means none.
        val raw = VsCodeTheme.syntaxColors(theme)
        assertEquals(VsCodeTheme.STYLE_ITALIC, raw["comment.style"])
        assertEquals(VsCodeTheme.STYLE_BOLD or VsCodeTheme.STYLE_ITALIC, raw["type.style"])
        assertEquals(null, raw["function.style"])
        val t = KiwiTheme("x", "X", "s", mapOf(), mapOf(), false, syntax = mapOf("dark" to raw))
        assertEquals(mapOf("comment" to 2, "type" to 3), KiwiCodeStream.fontStyles(t, dark = true))
        val round = KiwiTheme.fromJson("x", KiwiTheme("x", "X", "s", mapOf(), mapOf(), false, syntax = mapOf("dark" to VsCodeTheme.syntaxColors(theme))).toJson(), false, "x")
        assertEquals(VsCodeTheme.syntaxColors(theme), round.syntax["dark"])
    }

    @Test
    fun `code stream feed starts each file with a prompt and plays joke files`() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val feed = KiwiCodeStream.Feed(context, kotlin.random.Random(7))
        val lines = List(4000) { feed.next() }
        val prompts = lines.filter { it.startsWith(KiwiCodeStream.PROMPT) }.map { it.removePrefix(KiwiCodeStream.PROMPT) }
        assertTrue("files: $prompts", prompts.size > 10)
        assertTrue("no joke file in $prompts", prompts.any { it == "q_math.c" || it.startsWith("is_even") || it.startsWith("sleep_sort") })
        assertTrue("no KiwiFox source in $prompts", prompts.any { it.endsWith(".kt") && it[0].isUpperCase() })
        val h = KiwiCodeStream.Highlighter()
        h.spans("/* open")
        assertEquals(listOf("keyword", "string"), h.spans(KiwiCodeStream.PROMPT + "q_math.c").map { it.third })
        assertEquals(listOf("keyword"), h.spans("fun").map { it.third })
    }

    @Test
    fun `view text and icons are moved off a background they blend into`() {
        val darkPage = 0xFF1E1E2E.toInt()
        val stockBlack = 0xFF15141A.toInt()
        val fixed = KiwiContrast.readable(stockBlack, darkPage)!!
        assertTrue(KiwiPalette.contrast(fixed, darkPage) >= KiwiPalette.TEXT_CONTRAST)
        // Alpha (disabled text) is kept; readable colors are left alone.
        assertEquals(0x61, KiwiContrast.readable(0x6115141A, darkPage)!! ushr 24)
        assertEquals(null, KiwiContrast.readable(0xFFFBFBFE.toInt(), darkPage))
        assertEquals(null, KiwiContrast.readable(0xFF89B4FA.toInt(), darkPage))
        val states = android.content.res.ColorStateList(
            arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
            intArrayOf(0x6115141A, stockBlack),
        )
        val out = KiwiContrast.fix(states, darkPage)!!
        assertTrue(KiwiPalette.contrast(out.defaultColor, darkPage) >= KiwiPalette.TEXT_CONTRAST)
        assertEquals(null, KiwiContrast.fix(android.content.res.ColorStateList.valueOf(-1), darkPage))
        // Icons: one color is an icon; several colors are a logo or a photo.
        val icon = IntArray(16) { if (it % 3 == 0) 0 else stockBlack }
        assertEquals(stockBlack, KiwiContrast.singleColor(icon))
        val logo = IntArray(16) { if (it < 8) 0xFFFF9500.toInt() else 0xFF592ACB.toInt() }
        assertEquals(null, KiwiContrast.singleColor(logo))
    }

    @Test
    fun `every catalogue VS Code theme has its own coding font`() {
        val files = KiwiFonts.FONTS.map { it.file }.toSet()
        for (entry in ThemeCatalog.VS_CODE_ENTRIES) {
            val font = KiwiFonts.forCodeTheme(entry.name)
            assertTrue("${entry.name}: $font", font in files)
        }
        // Named, not the fallback, so a renamed catalogue entry is noticed.
        assertEquals("VictorMono.ttf", KiwiFonts.forCodeTheme("Night Owl"))
        assertEquals("SpaceMono.ttf", KiwiFonts.forCodeTheme("SynthWave '84"))
        assertEquals("GeistMono.ttf", KiwiFonts.forCodeTheme("GitHub"))
        assertEquals(KiwiFonts.DEFAULT_CODE_FONT, KiwiFonts.forCodeTheme("Some Other Theme"))
        assertEquals("Victor Mono", KiwiFonts.label("VictorMono.ttf"))
        // The bundled ones are in the app; the others download.
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val bundled = KiwiThemeManager.bundledFonts(context)
        for (font in KiwiFonts.FONTS) assertEquals(font.file, font.url == null, font.file in bundled)
    }

    @Test
    fun `code stream highlighter marks tokens`() {
        val h = KiwiCodeStream.Highlighter()
        val kinds = h.spans("    val x = foo(\"a\") // hi").map { it.third }
        assertEquals(listOf("keyword", "variable", "operator", "function", "string", "comment"), kinds)
        assertEquals(listOf("comment"), h.spans("/* start").map { it.third })
        assertEquals(listOf("comment", "keyword"), h.spans("end */ fun").map { it.third })
    }

    @Test
    fun `gray accents fall back to the keyword color`() {
        val theme = JSONObject(
            """{"colors":{"editor.background":"#272822","button.background":"#75715E"},
               "tokenColors":[{"scope":["comment"],"settings":{"foreground":"#88846F"}},
                              {"scope":"keyword","settings":{"foreground":"#F92672"}}]}""",
        )
        assertEquals("#F92672", VsCodeTheme.firefoxColors(theme).getString("icons").uppercase())
    }

    @Test
    fun `selection fragment picks labels and other extensions`() {
        val s = VsCodeTheme.Selection.parse(Uri.parse("https://open-vsx.org/extension/a/b#light=Ros%C3%A9%20Pine%20Dawn&dark=ext:x.y").fragment)
        assertEquals("Rosé Pine Dawn", s.light)
        assertEquals("ext:x.y", s.dark)
        assertNull(VsCodeTheme.Selection.parse("readme").light)
    }

    /**
     * Every catalogue entry converts, and its fragment names themes the extension has. Runs only with
     * KIWIFOX_VSIX_DIR: the entries' `.vsix` files named `<publisher>_<name>.vsix`. Writes the converted
     * colors to KIWIFOX_VSIX_DIR/converted.json for a preview sheet.
     */
    @Test
    fun `catalogue themes convert`() {
        val dir = System.getenv("KIWIFOX_VSIX_DIR")?.let(::File)?.takeIf { it.isDirectory } ?: return
        val out = JSONObject()
        for (entry in ThemeCatalog.VS_CODE_ENTRIES) {
            val uri = Uri.parse(entry.repoUrl)
            val selection = VsCodeTheme.Selection.parse(uri.fragment)
            val (pkg, read) = vsix(File(dir, uri.pathSegments.drop(1).joinToString("_") + ".vsix"))
            val variants = VsCodeTheme.variants(pkg, read)
            assertFalse("${entry.name}: no themes", variants.isEmpty())
            var (light, dark) = VsCodeTheme.pick(variants, selection)
            selection.light?.takeIf { it.startsWith("ext:") }?.let { spec ->
                val (p2, r2) = vsix(File(dir, spec.removePrefix("ext:").replace('.', '_') + ".vsix"))
                light = VsCodeTheme.pick(VsCodeTheme.variants(p2, r2), VsCodeTheme.Selection()).first
            }
            assertNotNull("${entry.name}: no dark theme", dark)
            if (selection.light != null) assertNotNull("${entry.name}: light '${selection.light}' not found", light)
            val manifest = VsCodeTheme.toManifest(entry.name, light?.json, dark?.json)
            val converted = ThemeConverter.convert(manifest, entry.name)
            val theme = JSONObject(converted.theme.toJson())
            out.put(entry.name, JSONObject().put("light", theme.getJSONObject("light")).put("dark", theme.getJSONObject("dark"))
                .put("variants", "${light?.label} / ${dark?.label}"))
            println("VSCODE ${entry.name}: light=${light?.label} dark=${dark?.label} notes=${converted.notes}")
        }
        File(dir, "converted.json").writeText(out.toString(2))
    }

    private fun vsix(file: File): Pair<JSONObject, (String) -> String?> {
        val texts = HashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(file.readBytes())).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.name.startsWith("extension/") && e.name.endsWith(".json")) {
                    texts[e.name.removePrefix("extension/")] = zip.readBytes().toString(Charsets.UTF_8)
                }
            }
        }
        val pkg = VsCodeTheme.parseJsonc(texts.getValue("package.json"))
        return pkg to { p: String -> texts[VsCodeTheme.normalize(p)] }
    }
}
