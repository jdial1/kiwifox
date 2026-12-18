/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.kiwifox

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.max
import kotlin.math.min

/**
 * Plays an animated WebP from assets/kiwifox/loops, centered and never stretched: [zoom] 0 fits the whole loop
 * in the view, 1 fills the view (cropping the sides), and values between grow it step by step.
 * The space above and below (or beside) the loop takes [top] and [bottom], the loop's own edge colors
 * (tools/make_loop_wallpapers.py prints them), and a short blend hides the seam.
 * Android's [AnimatedImageDrawable] (API 28+) decodes frames as it plays; older Android shows the first frame.
 */
private class LoopView(
    context: Context,
    asset: String,
    private val top: Int,
    private val bottom: Int,
    private val animates: Boolean,
) : View(context) {
    private val loop: Drawable? = load(context, asset)
    private val paint = Paint()
    private var shaderFor = Float.NaN
    var zoom = 0f
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }
    private var topBlend: LinearGradient? = null
    private var bottomBlend: LinearGradient? = null

    init {
        loop?.callback = this
    }

    override fun verifyDrawable(who: Drawable): Boolean = who === loop || super.verifyDrawable(who)

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (animates && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) (loop as? AnimatedImageDrawable)?.start()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) (loop as? AnimatedImageDrawable)?.stop()
    }

    override fun onDraw(canvas: Canvas) {
        val d = loop ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f || d.intrinsicWidth <= 0 || d.intrinsicHeight <= 0) return
        // Fit: the whole loop shows, at its own aspect ratio.
        val fit = min(w / d.intrinsicWidth, h / d.intrinsicHeight)
        val fill = max(w / d.intrinsicWidth, h / d.intrinsicHeight)
        val scale = fit + (fill - fit) * zoom
        val lw = d.intrinsicWidth * scale
        val lh = d.intrinsicHeight * scale
        val left = (w - lw) / 2f
        val y0 = (h - lh) / 2f
        val y1 = y0 + lh
        paint.shader = null
        paint.color = top
        canvas.drawRect(0f, 0f, w, y0 + 1f, paint)
        paint.color = bottom
        canvas.drawRect(0f, y1 - 1f, w, h, paint)
        if (left > 0f) {
            // A wide screen: fill the sides with the blend of both edge colors.
            paint.shader = LinearGradient(0f, y0, 0f, y1, top, bottom, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, y0, w, y1, paint)
            paint.shader = null
        }
        d.setBounds(left.toInt(), y0.toInt(), (left + lw).toInt(), y1.toInt())
        d.draw(canvas)
        if (y0 > 1f) {
            // Blend the loop's top and bottom rows into the fill colors.
            val blend = lh * BLEND
            if (shaderFor != y0) {
                shaderFor = y0
                topBlend = LinearGradient(0f, y0, 0f, y0 + blend, top, top and 0x00FFFFFF, Shader.TileMode.CLAMP)
                bottomBlend = LinearGradient(0f, y1 - blend, 0f, y1, bottom and 0x00FFFFFF, bottom, Shader.TileMode.CLAMP)
            }
            paint.shader = topBlend
            canvas.drawRect(0f, y0, w, y0 + blend, paint)
            paint.shader = bottomBlend
            canvas.drawRect(0f, y1 - blend, w, y1, paint)
            paint.shader = null
        }
    }

    private companion object {
        /** The part of the loop's height that blends into the fill color, at the top and at the bottom. */
        const val BLEND = 0.06f

        fun load(context: Context, asset: String): Drawable? = runCatching {
            val path = "kiwifox/loops/$asset.webp"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                ImageDecoder.decodeDrawable(ImageDecoder.createSource(context.assets, path))
            } else {
                context.assets.open(path).use { BitmapFactory.decodeStream(it) }
                    ?.let { BitmapDrawable(context.resources, it) }
            }
        }.getOrNull()
    }
}

/** A looping wallpaper from assets/kiwifox/loops/<asset>.webp; [top] and [bottom] are ARGB edge colors. */
@Composable
internal fun LoopWallpaper(asset: String, top: Int, bottom: Int, animate: Boolean, zoom: Float, modifier: Modifier) {
    AndroidView(
        factory = { LoopView(it, asset, top, bottom, animate) },
        update = { it.zoom = zoom },
        modifier = modifier,
    )
}
