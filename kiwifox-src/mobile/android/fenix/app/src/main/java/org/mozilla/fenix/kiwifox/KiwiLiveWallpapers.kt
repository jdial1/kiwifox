/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.kiwifox

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext

/**
 * Animated homepage wallpapers (Settings > Customize > Homepage wallpaper > Live wallpaper): looping
 * animations in assets/kiwifox/loops, made from tools/loop-src by tools/make_loop_wallpapers.py, and the
 * code stream ([CodeStreamWallpaper], no [loop]). Each plays only while it is on screen, and stands still
 * when the system's animations are off.
 */
enum class KiwiLiveWallpaper(
    val label: String,
    val summary: String,
    /** The animated WebP in assets/kiwifox/loops, or null for the code stream. */
    val loop: String?,
    /** The loop's top and bottom edge colors (ARGB), which fill the screen above and below it. */
    val loopTop: Long,
    val loopBottom: Long,
) {
    NIGHT_KITCHEN("Night kitchen", "Lanterns over a rooftop kitchen", "night_kitchen", 0xFF2B342A, 0xFF233730),
    ROOFTOP("Rooftop", "A city at dusk from a rooftop den", "rooftop", 0xFF07181A, 0xFF061314),
    HEX_GRID("Hex grid", "A neon grid that ripples", "hex_grid", 0xFF000000, 0xFF000000),
    RAINBOW_RINGS("Rainbow rings", "Spinning rings of color", "rainbow_rings", 0xFF262626, 0xFF262626),
    CORAL_CUBE("Coral cube", "A turning cube on dark gray", "coral_cube", 0xFF141418, 0xFF141418),
    VIOLET_CUBE("Violet cube", "A turning cube on violet", "violet_cube", 0xFF8738EA, 0xFF873BED),
    CODE_STREAM("Code stream", "Code typed out in the theme's syntax colors", null, 0, 0),
}

/** Plays [wallpaper], animated while it is on screen unless the system's animations are off. */
@Composable
internal fun LiveWallpaperCanvas(wallpaper: KiwiLiveWallpaper, modifier: Modifier) {
    val context = LocalContext.current
    val animate = remember {
        runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }
            .getOrDefault(1f) > 0f
    }
    key(wallpaper) {
        val loop = wallpaper.loop
        if (loop == null) {
            CodeStreamWallpaper(animate, modifier)
        } else {
            LoopWallpaper(
                loop,
                wallpaper.loopTop.toInt(),
                wallpaper.loopBottom.toInt(),
                animate,
                KiwiWallpaper.zoom,
                modifier,
            )
        }
    }
}
