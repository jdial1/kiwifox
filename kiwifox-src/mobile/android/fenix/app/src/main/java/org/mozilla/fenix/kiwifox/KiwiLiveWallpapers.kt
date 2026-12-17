/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.kiwifox

import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.withFrameNanos
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

/**
 * Animated homepage wallpapers (Settings > Customize > Homepage wallpaper > Live wallpaper), in the
 * spirit of popular Wallpaper Engine scenes, drawn in code: no pictures, no network. Each scene is a pure
 * function of the canvas size and the time in seconds, so it costs one draw pass per frame and nothing
 * while the homepage is not on screen. With system animations off, the scene stands still.
 */
enum class KiwiLiveWallpaper(
    val label: String,
    val summary: String,
    val draw: DrawScope.(Float) -> Unit,
    /** A looping animation in assets/kiwifox/loops (tools/make_loop_wallpapers.py), in place of [draw]. */
    val loop: String? = null,
    /** The loop's top and bottom edge colors (ARGB), which fill the screen above and below it. */
    val loopTop: Long = 0xFF000000,
    val loopBottom: Long = 0xFF000000,
) {
    RAIN("Rain on glass", "City lights through a rainy window", { t -> rain(t) }),
    STARS("Starry night", "Twinkling stars and shooting stars over the hills", { t -> stars(t) }),
    AURORA("Aurora", "Northern lights over snowy mountains", { t -> aurora(t) }),
    FIREFLIES("Fireflies", "Glowing fireflies in a dark forest", { t -> fireflies(t) }),
    SYNTHWAVE("Retro sunset", "A synthwave sun over a moving grid", { t -> synthwave(t) }),
    OCEAN("Ocean waves", "Layered waves at sunset", { t -> ocean(t) }),
    KIWI("Kiwi drift", "Kiwi slices floating up", { t -> kiwiDrift(t) }),

    // Looping animations (tools/loop-src); edge colors from tools/make_loop_wallpapers.py.
    NIGHT_KITCHEN("Night kitchen", "Lanterns over a rooftop kitchen", {}, "night_kitchen", 0xFF2B342A, 0xFF233730),
    ROOFTOP("Rooftop", "A city at dusk from a rooftop den", {}, "rooftop", 0xFF07181A, 0xFF061314),
    HEX_GRID("Hex grid", "A neon grid that ripples", {}, "hex_grid", 0xFF000000, 0xFF000000),
    RAINBOW_RINGS("Rainbow rings", "Spinning rings of color", {}, "rainbow_rings", 0xFF262626, 0xFF262626),
    CORAL_CUBE("Coral cube", "A turning cube on dark gray", {}, "coral_cube", 0xFF141418, 0xFF141418),
    VIOLET_CUBE("Violet cube", "A turning cube on violet", {}, "violet_cube", 0xFF8738EA, 0xFF873BED),
}

/** Draws [wallpaper], animated while it is on screen. */
@Composable
internal fun LiveWallpaperCanvas(wallpaper: KiwiLiveWallpaper, modifier: Modifier) {
    val context = LocalContext.current
    val animate = remember {
        runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }
            .getOrDefault(1f) > 0f
    }
    // Read only in the draw lambda, so a new frame redraws without recomposing.
    wallpaper.loop?.let { asset ->
        key(asset) {
            LoopWallpaper(asset, wallpaper.loopTop.toInt(), wallpaper.loopBottom.toInt(), animate, modifier)
        }
        return
    }
    val time = remember { mutableFloatStateOf(STILL_TIME) }
    if (animate) {
        LaunchedEffect(wallpaper) {
            val start = withFrameNanos { it }
            while (true) {
                withFrameNanos { now -> time.floatValue = STILL_TIME + (now - start) / 1e9f }
            }
        }
    }
    Canvas(modifier) { wallpaper.draw(this, time.floatValue) }
}

/** Where a still scene stands: a moment with a shooting star and drops on the glass. */
private const val STILL_TIME = 12.5f

/** A stable pseudo-random number in 0..1 for item [i], channel [k]. */
private fun rnd(i: Int, k: Int = 0): Float {
    val v = sin(i * 12.9898f + k * 78.233f) * 43758.547f
    return v - floor(v)
}

private fun frac(v: Float) = v - floor(v)

private fun DrawScope.sky(top: Color, middle: Color, bottom: Color) =
    drawRect(Brush.verticalGradient(listOf(top, middle, bottom), startY = 0f, endY = size.height))

private fun DrawScope.glow(center: Offset, radius: Float, color: Color, alpha: Float = 1f) = drawCircle(
    Brush.radialGradient(listOf(color.copy(alpha = alpha), color.copy(alpha = 0f)), center, radius),
    radius,
    center,
)

/** A ridge of hills or mountains across the bottom, from a few sine waves. */
private fun DrawScope.ridge(base: Float, height: Float, seed: Int, color: Color, sharp: Boolean = false) {
    val path = Path()
    val w = size.width
    path.moveTo(0f, size.height)
    val steps = 48
    for (s in 0..steps) {
        val x = w * s / steps
        val u = s.toFloat() / steps
        var y = sin(u * 5.1f + seed) * 0.5f + sin(u * 11.3f + seed * 2) * 0.3f + sin(u * 23.7f + seed * 3) * 0.2f
        if (sharp) y = 1f - abs(y) * 2f
        path.lineTo(x, base - height * (0.5f + 0.5f * y))
    }
    path.lineTo(w, size.height)
    path.close()
    drawPath(path, color)
}

private fun DrawScope.rain(t: Float) {
    sky(Color(0xFF141C2B), Color(0xFF232B3D), Color(0xFF3A2A3A))
    val w = size.width
    val h = size.height
    // Blurred city lights.
    val lights = listOf(Color(0xFFFFB347), Color(0xFFFF6B6B), Color(0xFF6BC5FF), Color(0xFFFFE08A), Color(0xFFB58CFF))
    for (i in 0 until 26) {
        val c = Offset(rnd(i, 1) * w, h * (0.35f + 0.6f * rnd(i, 2)))
        val r = min(w, h) * (0.05f + 0.09f * rnd(i, 3))
        val pulse = 0.35f + 0.25f * sin(t * (0.3f + rnd(i, 4)) + i)
        glow(c, r, lights[i % lights.size], pulse)
    }
    // Rain falling behind the glass.
    for (i in 0 until 140) {
        val speed = h * (1.1f + rnd(i, 5))
        val y = frac(rnd(i, 6) + t * speed / h) * (h + 80f) - 40f
        val x = rnd(i, 7) * w + (y / h) * 30f
        drawLine(Color(0x55C8D8F0), Offset(x, y), Offset(x + 4f, y + 26f + 20f * rnd(i, 8)), 1.6f, StrokeCap.Round)
    }
    // Drops on the glass: most sit still, some slide down and leave a trail.
    for (i in 0 until 70) {
        val r = 3f + 9f * rnd(i, 9) * rnd(i, 10)
        val x = rnd(i, 11) * w
        val sliding = rnd(i, 12) > 0.78f
        val y = if (sliding) {
            frac(rnd(i, 13) + t * (0.02f + 0.05f * rnd(i, 14))) * (h + 40f) - 20f
        } else {
            rnd(i, 15) * h
        }
        if (sliding) {
            drawLine(Color(0x22DDE8FF), Offset(x, y - h * 0.15f), Offset(x, y), r * 0.6f, StrokeCap.Round)
        }
        drawCircle(Color(0x33DDE8FF), r, Offset(x, y))
        drawCircle(Color(0x88FFFFFF), r * 0.3f, Offset(x - r * 0.3f, y - r * 0.35f))
    }
}

private fun DrawScope.stars(t: Float) {
    sky(Color(0xFF0B1030), Color(0xFF1E1650), Color(0xFF4A2A6A))
    val w = size.width
    val h = size.height
    for (i in 0 until 220) {
        val c = Offset(rnd(i, 1) * w, rnd(i, 2) * h * 0.8f)
        val twinkle = 0.45f + 0.55f * (0.5f + 0.5f * sin(t * (1f + 3f * rnd(i, 3)) + i * 1.7f))
        drawCircle(Color.White.copy(alpha = twinkle * (0.4f + 0.6f * rnd(i, 4))), 0.8f + 1.8f * rnd(i, 5), c)
    }
    // A shooting star every few seconds, each on its own path.
    val period = 4.5f
    val n = floor(t / period).toInt()
    val p = (t - n * period) / 1.1f
    if (p in 0f..1f) {
        val start = Offset(w * (0.2f + 0.7f * rnd(n, 6)), h * (0.05f + 0.3f * rnd(n, 7)))
        val dir = Offset(-w * 0.45f, h * 0.22f)
        val head = start + dir * p
        val tail = start + dir * (p - 0.25f).coerceAtLeast(0f)
        val fade = sin(p * PI.toFloat())
        drawLine(
            Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = fade)), tail, head),
            tail,
            head,
            3f,
            StrokeCap.Round,
        )
        glow(head, 14f, Color.White, fade)
    }
    ridge(h * 0.9f, h * 0.18f, 3, Color(0xFF221840))
    ridge(h, h * 0.16f, 7, Color(0xFF140E28))
}

private fun DrawScope.aurora(t: Float) {
    sky(Color(0xFF041420), Color(0xFF082A36), Color(0xFF0F3A44))
    val w = size.width
    val h = size.height
    for (i in 0 until 120) {
        drawCircle(Color.White.copy(alpha = 0.3f + 0.5f * rnd(i, 2)), 0.6f + 1.2f * rnd(i, 3), Offset(rnd(i, 1) * w, rnd(i, 4) * h * 0.6f))
    }
    val bands = listOf(Color(0xFF4DFFB0), Color(0xFF3FD9FF), Color(0xFFB57BFF))
    bands.forEachIndexed { b, color ->
        val top = h * (0.12f + 0.1f * b)
        val depth = h * (0.22f + 0.05f * b)
        val path = Path()
        val steps = 40
        for (s in 0..steps) {
            val u = s.toFloat() / steps
            val y = top + h * 0.06f * sin(u * 6f + t * (0.35f + 0.12f * b) + b * 2f) + h * 0.03f * sin(u * 13f - t * 0.5f)
            if (s == 0) path.moveTo(0f, y) else path.lineTo(w * u, y)
        }
        for (s in steps downTo 0) {
            val u = s.toFloat() / steps
            path.lineTo(w * u, top + depth + h * 0.04f * sin(u * 4f + t * 0.3f + b))
        }
        path.close()
        val shimmer = 0.35f + 0.2f * sin(t * 0.8f + b * 1.3f)
        drawPath(
            path,
            Brush.verticalGradient(
                listOf(color.copy(alpha = 0f), color.copy(alpha = shimmer), color.copy(alpha = 0f)),
                startY = top - h * 0.08f,
                endY = top + depth + h * 0.05f,
            ),
        )
    }
    ridge(h * 0.86f, h * 0.24f, 11, Color(0xFFDCEBF2), sharp = true)
    ridge(h * 0.94f, h * 0.14f, 5, Color(0xFF0C2530), sharp = true)
}

private fun DrawScope.fireflies(t: Float) {
    sky(Color(0xFF06130E), Color(0xFF0D2418), Color(0xFF112E1C))
    val w = size.width
    val h = size.height
    // Pine trees, far and near.
    fun tree(x: Float, base: Float, height: Float, color: Color) {
        val path = Path().apply {
            moveTo(x, base - height)
            lineTo(x + height * 0.28f, base)
            lineTo(x - height * 0.28f, base)
            close()
        }
        drawPath(path, color)
    }
    for (i in 0 until 14) tree(rnd(i, 1) * w, h * 0.78f, h * (0.25f + 0.15f * rnd(i, 2)), Color(0xFF0F2A1C))
    for (i in 0 until 8) tree(rnd(i, 3) * w, h * 1.02f, h * (0.35f + 0.2f * rnd(i, 4)), Color(0xFF061209))
    for (i in 0 until 45) {
        val x = w * (rnd(i, 5) + 0.06f * sin(t * (0.2f + 0.3f * rnd(i, 6)) + i))
        val y = h * (0.2f + 0.75f * rnd(i, 7) + 0.04f * cos(t * (0.25f + 0.3f * rnd(i, 8)) + i * 2))
        val blink = (0.5f + 0.5f * sin(t * (0.8f + 1.5f * rnd(i, 9)) + i * 3f)).let { it * it }
        glow(Offset(x, y), 26f + 14f * rnd(i, 10), Color(0xFFD9FF6B), 0.55f * blink)
        drawCircle(Color(0xFFF6FFC8).copy(alpha = blink), 2.4f, Offset(x, y))
    }
}

private fun DrawScope.synthwave(t: Float) {
    val w = size.width
    val h = size.height
    val horizon = h * 0.58f
    sky(Color(0xFF1A0B3D), Color(0xFF5A1A7A), Color(0xFFFF4F8B))
    for (i in 0 until 60) drawCircle(Color.White.copy(alpha = 0.5f * rnd(i, 2)), 1.2f, Offset(rnd(i, 1) * w, rnd(i, 3) * horizon * 0.6f))
    // Striped sun.
    val sunR = min(w, h) * 0.24f
    val sunC = Offset(w / 2, horizon - sunR * 0.35f)
    glow(sunC, sunR * 1.8f, Color(0xFFFF7AB6), 0.5f)
    drawCircle(Brush.verticalGradient(listOf(Color(0xFFFFE66D), Color(0xFFFF6FA5)), sunC.y - sunR, sunC.y + sunR), sunR, sunC)
    // Stripes across the lower half of the sun, cut to its circle.
    val sunShape = Path().apply { addOval(Rect(sunC, sunR)) }
    clipPath(sunShape) {
        for (s in 0 until 6) {
            val y = sunC.y + sunR * (0.05f + 0.16f * s)
            drawRect(Color(0xFF5A1A7A), Offset(sunC.x - sunR, y), Size(sunR * 2, 2f + s * 2.2f))
        }
    }
    ridge(horizon, h * 0.1f, 4, Color(0xFF2A0F4A), sharp = true)
    // Ground and a grid that runs toward the viewer.
    drawRect(Brush.verticalGradient(listOf(Color(0xFF1B0730), Color(0xFF09020F)), horizon, h), Offset(0f, horizon), Size(w, h - horizon))
    val line = Color(0xFFFF4FD8)
    for (k in -12..12) {
        val xb = w / 2 + k * w * 0.16f
        drawLine(line.copy(alpha = 0.7f), Offset(w / 2 + k * w * 0.02f, horizon), Offset(xb, h), 2f)
    }
    for (r in 0 until 14) {
        val z = frac(r / 14f - t * 0.12f)
        val y = horizon + (h - horizon) * z * z
        drawLine(line.copy(alpha = 0.25f + 0.6f * z), Offset(0f, y), Offset(w, y), 2f)
    }
}

private fun DrawScope.ocean(t: Float) {
    val w = size.width
    val h = size.height
    val sea = h * 0.48f
    sky(Color(0xFF2B2E6B), Color(0xFFE0698A), Color(0xFFFFC27A))
    val sun = Offset(w * 0.62f, sea - h * 0.04f)
    glow(sun, w * 0.35f, Color(0xFFFFD27A), 0.6f)
    drawCircle(Color(0xFFFFE3A3), w * 0.09f, sun)
    val layers = listOf(Color(0xFF6E4C8C), Color(0xFF4B3F86), Color(0xFF2E3470), Color(0xFF1C2252), Color(0xFF111638))
    layers.forEachIndexed { i, color ->
        val base = sea + (h - sea) * (i / layers.size.toFloat())
        val amp = h * (0.008f + 0.006f * i)
        val speed = 0.4f + 0.25f * i
        fun surface(u: Float) = base + amp * sin(u * (8f + i * 2) + t * speed + i) + amp * 0.5f * sin(u * 23f - t * speed * 1.4f)
        val path = Path()
        path.moveTo(0f, h)
        val steps = 60
        for (s in 0..steps) {
            val u = s.toFloat() / steps
            path.lineTo(w * u, surface(u))
        }
        path.lineTo(w, h)
        path.close()
        drawPath(path, color)
        // The sun's reflection: short glints on this layer's crest, under the sun, fading in and out.
        if (i < 3) {
            for (g in 0 until 5) {
                val u = (sun.x + w * (0.035f + 0.03f * i) * (rnd(g + i * 7, 1) * 2f - 1f)) / w
                val a = (0.5f + 0.5f * sin(t * 1.6f + g * 1.9f + i)).let { it * it } * (0.75f - 0.2f * i)
                val y = surface(u) + amp * 0.6f
                val half = w * (0.012f + 0.006f * i)
                drawLine(Color(0xFFFFE3A3).copy(alpha = a), Offset(w * u - half, y), Offset(w * u + half, y), 3f, StrokeCap.Round)
            }
        }
    }
}

private fun DrawScope.kiwiSlice(c: Offset, r: Float) {
    drawCircle(Color(0xFF6B4423), r, c)
    drawCircle(Brush.radialGradient(listOf(Color(0xFFB8DD6A), Color(0xFF7FB51F)), c, r), r * 0.9f, c)
    drawCircle(Color(0xFFF3EFC4), r * 0.3f, c)
    for (s in 0 until 12) {
        val a = s * (2 * PI.toFloat() / 12)
        val p = c + Offset(cos(a), sin(a)) * (r * 0.45f)
        rotate(s * 30f, p) { drawOval(Color(0xFF2A1A0E), p - Offset(r * 0.09f, r * 0.04f), Size(r * 0.18f, r * 0.08f)) }
    }
}

private fun DrawScope.kiwiDrift(t: Float) {
    sky(Color(0xFFF4FBE8), Color(0xFFD7EEB4), Color(0xFFB7DD8A))
    val w = size.width
    val h = size.height
    for (i in 0 until 16) {
        val r = min(w, h) * (0.05f + 0.07f * rnd(i, 1))
        val y = h + r - frac(rnd(i, 2) + t * (0.015f + 0.02f * rnd(i, 3))) * (h + 2 * r)
        val x = w * rnd(i, 4) + w * 0.05f * sin(t * 0.4f + i)
        rotate(t * (10f + 25f * rnd(i, 5)) * (if (i % 2 == 0) 1 else -1), Offset(x, y)) {
            kiwiSlice(Offset(x, y), r)
        }
    }
}
