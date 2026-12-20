/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.kiwifox

import android.content.Context
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/** Every bundled icon pack loads, and every icon draws in the toolbar's icon color. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KiwiIconPacksTest {
    @Test
    fun `bundled packs draw every icon in the icon color`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tint = 0xFFFF0000.toInt()
        val expected = mapOf("chrome" to 11, "edge" to 11, "brave" to 10, "duckduckgo" to 8, "rounded" to 11, "phosphor" to 11)
        for ((pack, count) in expected) {
            val files = KiwiIconPacks.files(context, pack, null)
            assertEquals("$pack files", count, files.size)
            val icons = KiwiIconPacks.render(context, pack, null, tint)
            assertEquals("$pack icons drawn", count, icons.size)
            for ((key, image) in icons) {
                val bitmap = image.asAndroidBitmap()
                var tinted = 0
                for (x in 0 until bitmap.width) for (y in 0 until bitmap.height) {
                    val p = bitmap.getPixel(x, y)
                    if ((p ushr 24) > 0x80 && (p shr 16 and 0xFF) > 0xC0 && (p shr 8 and 0xFF) < 0x40) tinted++
                }
                assertTrue("$pack/$key has no pixels in the icon color", tinted > 4)
            }
        }
    }

    @Test
    fun `browser look-alike themes get their browser's pack`() {
        fun named(name: String) = KiwiTheme(id = "t", name = name, source = "", builtIn = true, light = emptyMap(), dark = emptyMap())
        assertEquals("chrome", KiwiIconPacks.browserPack(named("Chrome")))
        assertEquals("chrome", KiwiIconPacks.browserPack(named("Google Chrome Dark")))
        assertEquals("edge", KiwiIconPacks.browserPack(named("Microsoft Edge Light")))
        assertEquals("edge", KiwiIconPacks.browserPack(named("Edge Black")))
        assertEquals("brave", KiwiIconPacks.browserPack(named("Brave Dark")))
        assertEquals(null, KiwiIconPacks.browserPack(named("Cutting Edge")))
        assertEquals(null, KiwiIconPacks.browserPack(named("Dracula")))
    }
}
