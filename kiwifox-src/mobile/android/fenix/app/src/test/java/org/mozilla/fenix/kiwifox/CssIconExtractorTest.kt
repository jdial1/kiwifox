/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.kiwifox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Toolbar icons from userChrome.css: selectors, cascade, var() and relative files (forms seen in real themes). */
@RunWith(RobolectricTestRunner::class)
class CssIconExtractorTest {

    @Test
    fun `plain button rule with a relative file (edge-frfox)`() {
        val css = CssBundler.bundle("chrome/userChrome.css") {
            if (it == "chrome/userChrome.css") "#back-button {\n  list-style-image: url(\"icons/back.svg\") !important;\n}" else null
        }
        assertEquals(mapOf("back" to "repo:chrome/icons/back.svg"), CssIconExtractor.extract(css))
    }

    @Test
    fun `imported file resolves parent folders`() {
        val files = mapOf(
            "chrome/userChrome.css" to "@import \"theme/buttons.css\";",
            "chrome/theme/buttons.css" to "#reload-button { list-style-image: url(../icons/reload.svg); }",
        )
        val css = CssBundler.bundle("chrome/userChrome.css") { files[it] }
        assertEquals("repo:chrome/icons/reload.svg", CssIconExtractor.extract(css)["reload"])
    }

    @Test
    fun `var on root with a data url (firefox-gnome-theme)`() {
        val css = """
            :root { --gnome-icon-go-previous-symbolic: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg'%3E%3C/svg%3E"); }
            #nav-bar #back-button { list-style-image: var(--gnome-icon-go-previous-symbolic) !important; }
        """.trimIndent()
        val url = CssIconExtractor.extract(css)["back"]
        assertNotNull(url)
        assertTrue(url!!.startsWith("data:image/svg+xml,"))
    }

    @Test
    fun `icon element inside the button, and nesting (firefox-one)`() {
        val css = """
            #home-button image { list-style-image: url("https://example.com/home.svg"); }
            #nav-bar { & #PanelUI-menu-button>.toolbarbutton-badge-stack>.toolbarbutton-icon { list-style-image: url("https://example.com/menu.png"); } }
        """.trimIndent()
        val icons = CssIconExtractor.extract(css)
        assertEquals("https://example.com/home.svg", icons["home"])
        assertEquals("https://example.com/menu.png", icons["menu"])
    }

    @Test
    fun `states, firefox icons and other properties are ignored`() {
        val css = """
            #star-button[starred] { list-style-image: url("https://example.com/starred.svg"); }
            #back-button:hover { list-style-image: url("https://example.com/hover.svg"); }
            #back-button:-moz-locale-dir(rtl) > .toolbarbutton-icon { list-style-image: url("https://example.com/rtl.svg"); }
            #forward-button { list-style-image: url("chrome://browser/skin/forward.svg"); }
            #home-button { margin: 0 !important; }
        """.trimIndent()
        assertTrue(CssIconExtractor.extract(css).isEmpty())
    }

    @Test
    fun `important wins over a later plain rule`() {
        val css = """
            #back-button { list-style-image: url("https://example.com/a.svg") !important; }
            #back-button { list-style-image: url("https://example.com/b.svg"); }
        """.trimIndent()
        assertEquals("https://example.com/a.svg", CssIconExtractor.extract(css)["back"])
    }

    @Test
    fun `selectors that style other things are not buttons`() {
        assertNull(CssIconExtractor.buttonOf("#back-button > .toolbarbutton-text"))
        assertNull(CssIconExtractor.buttonOf("#context-back"))
        assertEquals("newtab", CssIconExtractor.buttonOf("#TabsToolbar #new-tab-button"))
        assertEquals("back", CssIconExtractor.buttonOf("#nav-bar-customization-target > #back-button"))
    }

    @Test
    fun `svg reader draws filled, stroked and grouped shapes`() {
        val svg = """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 16 16">
              <g transform="translate(1 1)" fill="context-fill"><path d="M0 0h14v2H0z"/></g>
              <circle cx="8" cy="8" r="3" fill="none" stroke="currentColor" stroke-width="2"/>
              <rect x="1" y="12" width="14" height="2" fill="#ff0000"/>
            </svg>
        """.trimIndent()
        assertNotNull(KiwiSvg.parse(svg))
        assertNull(KiwiSvg.parse("<svg viewBox='0 0 16 16'><text>hi</text></svg>"))
        assertEquals("svg", KiwiThemeIcons.kind(svg.toByteArray()))
    }

    @Test
    fun `every bundled icon pack icon is drawable and covers every key`() {
        for (pack in listOf("chrome", "edge")) {
            val dir = java.io.File("src/main/assets/kiwifox/icons/$pack")
            assertTrue("missing $dir", dir.isDirectory)
            for (key in CssIconExtractor.BUTTONS.keys) {
                val file = java.io.File(dir, "$key.svg")
                assertTrue("missing $pack/$key.svg", file.isFile)
                assertNotNull("$pack/$key.svg does not parse", KiwiSvg.parse(file.readText()))
            }
        }
    }
}
