/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.kiwifox

import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import java.util.WeakHashMap

/**
 * The last check on View text and icons ([KiwiViewTint]): a color that does not stand out from the
 * color behind it is moved toward black or white ([KiwiPalette.readable]), its hue and alpha kept.
 * Colors that already stand out, on purpose dim ones included, are not touched.
 */
internal object KiwiContrast {
    /** Below this, text or an icon is hard to see (the WCAG minimum for large text and icons). */
    const val MINIMUM = 3.0

    /** What a fixed color is moved to: comfortable body text. */
    private const val TARGET = KiwiPalette.TEXT_CONTRAST

    private const val SAMPLE_PX = 24
    private const val SOLID_ALPHA = 0x80
    private const val SAME_COLOR = 48

    private val NONE = Any()
    private val iconColors = WeakHashMap<Any, Any>()

    /**
     * [color] made readable on [back], or null when it already is (or is fully transparent). Judged
     * without its alpha: a color dimmed on purpose (disabled text) keeps its alpha on the fixed hue.
     */
    fun readable(color: Int, back: Int): Int? {
        val alpha = color ushr 24
        if (alpha == 0) return null
        val opaque = KiwiPalette.opaque(color)
        if (KiwiPalette.contrast(opaque, back) >= MINIMUM) return null
        val fixed = KiwiPalette.readable(opaque, listOf(back), TARGET)
        return (alpha shl 24) or (fixed and 0xFFFFFF)
    }

    private val STATE_SETS = arrayOf(
        intArrayOf(-android.R.attr.state_enabled),
        intArrayOf(android.R.attr.state_checked),
        intArrayOf(android.R.attr.state_selected),
        intArrayOf(android.R.attr.state_activated),
        intArrayOf(android.R.attr.state_pressed),
        intArrayOf(),
    )
    private val QUERIES = arrayOf(
        intArrayOf(),
        intArrayOf(android.R.attr.state_enabled, android.R.attr.state_checked),
        intArrayOf(android.R.attr.state_enabled, android.R.attr.state_selected),
        intArrayOf(android.R.attr.state_enabled, android.R.attr.state_activated),
        intArrayOf(android.R.attr.state_enabled, android.R.attr.state_pressed),
        intArrayOf(android.R.attr.state_enabled),
    )

    /** [csl] with every unreadable state color fixed (common states kept), or null when nothing changes. */
    fun fix(csl: ColorStateList, back: Int): ColorStateList? {
        if (!csl.isStateful) return readable(csl.defaultColor, back)?.let(ColorStateList::valueOf)
        var changed = false
        val colors = IntArray(STATE_SETS.size) { i ->
            val c = csl.getColorForState(QUERIES[i], csl.defaultColor)
            readable(c, back)?.also { changed = true } ?: c
        }
        return if (changed) ColorStateList(STATE_SETS, colors) else null
    }

    /**
     * The one color of a single-color icon (most of Firefox's vector icons), or null for photos,
     * favicons, colorful logos and empty drawables. Drawn once at 24 px and cached per drawable kind.
     */
    fun iconColor(drawable: Drawable): Int? {
        if (drawable is BitmapDrawable) return null
        val key: Any = drawable.constantState ?: drawable
        iconColors[key]?.let { return it as? Int }
        val color = runCatching { sample(drawable) }.getOrNull()
        iconColors[key] = color ?: NONE
        return color
    }

    private fun sample(drawable: Drawable): Int? {
        val w = drawable.intrinsicWidth
        val h = drawable.intrinsicHeight
        if (w <= 0 || h <= 0) return null
        val bitmap = Bitmap.createBitmap(SAMPLE_PX, SAMPLE_PX, Bitmap.Config.ARGB_8888)
        val copy = drawable.constantState?.newDrawable()?.mutate() ?: return null
        copy.setBounds(0, 0, SAMPLE_PX, SAMPLE_PX)
        copy.draw(Canvas(bitmap))
        val pixels = IntArray(SAMPLE_PX * SAMPLE_PX)
        bitmap.getPixels(pixels, 0, SAMPLE_PX, 0, 0, SAMPLE_PX, SAMPLE_PX)
        bitmap.recycle()
        return singleColor(pixels)
    }

    /** The color all solid [pixels] share (within a small distance), or null when there are several. */
    fun singleColor(pixels: IntArray): Int? {
        var first: Int? = null
        for (p in pixels) {
            if ((p ushr 24) < SOLID_ALPHA) continue
            val c = p or -0x1000000
            val f = first
            if (f == null) {
                first = c
            } else if (distance(f, c) > SAME_COLOR) {
                return null
            }
        }
        return first
    }

    private fun distance(a: Int, b: Int): Int =
        maxOf(
            kotlin.math.abs((a shr 16 and 0xFF) - (b shr 16 and 0xFF)),
            kotlin.math.abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)),
            kotlin.math.abs((a and 0xFF) - (b and 0xFF)),
        )
}
