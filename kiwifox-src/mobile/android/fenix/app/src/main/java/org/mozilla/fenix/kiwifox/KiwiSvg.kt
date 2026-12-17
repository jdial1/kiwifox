/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.kiwifox

import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.Xml
import androidx.core.graphics.PathParser
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import kotlin.math.min

/**
 * The small part of SVG that toolbar icons use: `path`, `rect`, `circle`, `ellipse`, `polygon`, `polyline` and
 * `line`, in `g` groups with `transform`, filled and/or stroked. A paint of `context-fill`, `context-stroke` or
 * `currentColor`, or no paint at all, follows the toolbar's icon color (as desktop's `-moz-context-properties`);
 * a fixed color stays. Gradients, masks, text and images are not drawn.
 */
class KiwiSvg private constructor(private val viewBox: RectF, private val shapes: List<Shape>) {
    /** [fill] / [stroke]: null = none; [TINT] = the icon color; else ARGB. */
    private class Shape(
        val path: Path,
        val fill: Int?,
        val stroke: Int?,
        val strokeWidth: Float,
        val opacity: Float,
        val cap: Paint.Cap,
        val join: Paint.Join,
    )

    /** Draws the icon centered in [bounds], aspect ratio kept, with [tint] for the theme-colored parts. */
    fun draw(canvas: Canvas, bounds: Rect, tint: Int, alpha: Int, filter: ColorFilter?) {
        if (viewBox.width() <= 0f || viewBox.height() <= 0f) return
        val scale = min(bounds.width() / viewBox.width(), bounds.height() / viewBox.height())
        canvas.save()
        canvas.translate(
            bounds.left + (bounds.width() - viewBox.width() * scale) / 2f,
            bounds.top + (bounds.height() - viewBox.height() * scale) / 2f,
        )
        canvas.scale(scale, scale)
        canvas.translate(-viewBox.left, -viewBox.top)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (s in shapes) {
            fun color(spec: Int): Int {
                val c = if (spec == TINT) tint else spec
                val a = ((c ushr 24) * s.opacity * alpha / 255f).toInt().coerceIn(0, 255)
                return (c and 0xFFFFFF) or (a shl 24)
            }
            paint.colorFilter = filter
            s.fill?.let {
                paint.style = Paint.Style.FILL
                paint.color = color(it)
                canvas.drawPath(s.path, paint)
            }
            s.stroke?.let {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = s.strokeWidth
                paint.strokeCap = s.cap
                paint.strokeJoin = s.join
                paint.color = color(it)
                canvas.drawPath(s.path, paint)
            }
        }
        canvas.restore()
    }

    companion object {
        /** Stands for "the icon color" in a [Shape]; real colors here are always opaque or translucent ARGB. */
        private const val TINT = 0x00010203
        private const val MAX_ELEMENTS = 2000

        /** Parses an SVG document; null when it has nothing drawable. */
        @Suppress("LongMethod", "CyclomaticComplexMethod", "NestedBlockDepth")
        fun parse(text: String): KiwiSvg? = runCatching {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(StringReader(text))
            val shapes = ArrayList<Shape>()
            var viewBox: RectF? = null
            // Inherited state per open element.
            class State(
                val matrix: Matrix,
                val fill: String?,
                val stroke: String?,
                val strokeWidth: Float,
                val opacity: Float,
                val fillOpacity: Float,
                val strokeOpacity: Float,
                val evenOdd: Boolean,
                val cap: Paint.Cap,
                val join: Paint.Join,
                val hidden: Boolean,
            )
            val stack = ArrayDeque<State>()
            stack.addLast(State(Matrix(), null, null, 1f, 1f, 1f, 1f, false, Paint.Cap.BUTT, Paint.Join.MITER, false))
            var count = 0
            while (parser.next() != XmlPullParser.END_DOCUMENT && count < MAX_ELEMENTS) {
                when (parser.eventType) {
                    XmlPullParser.START_TAG -> {
                        count++
                        val name = parser.name.substringAfter(':')
                        val attrs = HashMap<String, String>()
                        for (i in 0 until parser.attributeCount) attrs[parser.getAttributeName(i).substringAfter(':')] = parser.getAttributeValue(i)
                        attrs.remove("style")?.let { style ->
                            for (decl in style.split(';')) {
                                val k = decl.substringBefore(':', "").trim()
                                val v = decl.substringAfter(':', "").trim()
                                if (k.isNotEmpty() && v.isNotEmpty()) attrs[k] = v
                            }
                        }
                        val parent = stack.last()
                        val matrix = Matrix(parent.matrix)
                        attrs["transform"]?.let { matrix.preConcat(transform(it)) }
                        val hidden = parent.hidden || name in HIDDEN_ELEMENTS ||
                            attrs["display"] == "none" || attrs["visibility"] == "hidden"
                        val state = State(
                            matrix = matrix,
                            fill = attrs["fill"] ?: parent.fill,
                            stroke = attrs["stroke"] ?: parent.stroke,
                            strokeWidth = attrs["stroke-width"]?.let(::number) ?: parent.strokeWidth,
                            opacity = parent.opacity * (attrs["opacity"]?.let(::fraction) ?: 1f),
                            fillOpacity = attrs["fill-opacity"]?.let(::fraction) ?: parent.fillOpacity,
                            strokeOpacity = attrs["stroke-opacity"]?.let(::fraction) ?: parent.strokeOpacity,
                            evenOdd = attrs["fill-rule"]?.let { it == "evenodd" } ?: parent.evenOdd,
                            cap = when (attrs["stroke-linecap"]) {
                                "round" -> Paint.Cap.ROUND
                                "square" -> Paint.Cap.SQUARE
                                null -> parent.cap
                                else -> Paint.Cap.BUTT
                            },
                            join = when (attrs["stroke-linejoin"]) {
                                "round" -> Paint.Join.ROUND
                                "bevel" -> Paint.Join.BEVEL
                                null -> parent.join
                                else -> Paint.Join.MITER
                            },
                            hidden = hidden,
                        )
                        stack.addLast(state)
                        if (name == "svg" && viewBox == null) {
                            viewBox = attrs["viewBox"]?.let { vb ->
                                val n = numbers(vb)
                                if (n.size == 4) RectF(n[0], n[1], n[0] + n[2], n[1] + n[3]) else null
                            } ?: run {
                                val w = attrs["width"]?.let(::number) ?: DEFAULT_SIZE
                                val h = attrs["height"]?.let(::number) ?: DEFAULT_SIZE
                                RectF(0f, 0f, w, h)
                            }
                        }
                        if (hidden) continue
                        val path = shapePath(name, attrs) ?: continue
                        path.fillType = if (state.evenOdd) Path.FillType.EVEN_ODD else Path.FillType.WINDING
                        path.transform(matrix)
                        // SVG fills black when nothing says otherwise; on a toolbar that is the icon color.
                        val fill = paint(state.fill ?: "context-fill", state.fillOpacity)
                        val stroke = state.stroke?.let { paint(it, state.strokeOpacity) }
                        if (fill == null && stroke == null) continue
                        shapes.add(
                            Shape(
                                path = path,
                                fill = fill.takeIf { name != "line" && name != "polyline" || state.fill != null },
                                stroke = stroke,
                                strokeWidth = state.strokeWidth * matrix.scaleFactor(),
                                opacity = state.opacity,
                                cap = state.cap,
                                join = state.join,
                            ),
                        )
                    }
                    XmlPullParser.END_TAG -> if (stack.size > 1) stack.removeLast()
                }
            }
            val box = viewBox ?: return@runCatching null
            if (shapes.isEmpty()) null else KiwiSvg(box, shapes)
        }.getOrNull()

        private const val DEFAULT_SIZE = 16f
        private val HIDDEN_ELEMENTS = setOf("defs", "clipPath", "mask", "symbol", "title", "desc", "metadata", "style")
        private val NUMBER = Regex("""[-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?""")

        private fun numbers(s: String): List<Float> = NUMBER.findAll(s).mapNotNull { it.value.toFloatOrNull() }.toList()

        private fun number(s: String): Float? = NUMBER.find(s)?.value?.toFloatOrNull()

        private fun fraction(s: String): Float? {
            if (s.startsWith("context")) return 1f
            val v = number(s) ?: return null
            return (if (s.trim().endsWith("%")) v / 100f else v).coerceIn(0f, 1f)
        }

        /** A paint value as [TINT], an ARGB color, or null for `none`. */
        private fun paint(value: String, opacity: Float): Int? {
            val v = value.trim()
            val argb = when {
                v == "none" || v == "transparent" -> return null
                v.startsWith("context-") || v.equals("currentColor", ignoreCase = true) || v.startsWith("url(") -> TINT
                else -> runCatching { ThemeConverter.parseColor("svg", v) }.getOrNull()
                    ?.let { c -> ((c.a * 255).toInt().coerceIn(0, 255) shl 24) or (c.r shl 16) or (c.g shl 8) or c.b }
                    ?: TINT
            }
            if (argb == TINT) return TINT
            val a = ((argb ushr 24) * opacity).toInt().coerceIn(0, 255)
            return (argb and 0xFFFFFF) or (a shl 24)
        }

        @Suppress("CyclomaticComplexMethod")
        private fun shapePath(name: String, a: Map<String, String>): Path? {
            fun f(key: String, default: Float = 0f) = a[key]?.let(::number) ?: default
            return when (name) {
                "path" -> a["d"]?.let { d -> runCatching { PathParser.createPathFromPathData(d) }.getOrNull() }
                "rect" -> {
                    val w = f("width")
                    val h = f("height")
                    if (w <= 0f || h <= 0f) return null
                    val rx = a["rx"]?.let(::number) ?: a["ry"]?.let(::number) ?: 0f
                    val ry = a["ry"]?.let(::number) ?: rx
                    Path().apply { addRoundRect(RectF(f("x"), f("y"), f("x") + w, f("y") + h), rx, ry, Path.Direction.CW) }
                }
                "circle" -> f("r").takeIf { it > 0f }?.let { r -> Path().apply { addCircle(f("cx"), f("cy"), r, Path.Direction.CW) } }
                "ellipse" -> Path().apply {
                    addOval(RectF(f("cx") - f("rx"), f("cy") - f("ry"), f("cx") + f("rx"), f("cy") + f("ry")), Path.Direction.CW)
                }
                "line" -> Path().apply { moveTo(f("x1"), f("y1")); lineTo(f("x2"), f("y2")) }
                "polygon", "polyline" -> {
                    val n = numbers(a["points"] ?: return null)
                    if (n.size < 4) return null
                    Path().apply {
                        moveTo(n[0], n[1])
                        var i = 2
                        while (i + 1 < n.size) { lineTo(n[i], n[i + 1]); i += 2 }
                        if (name == "polygon") close()
                    }
                }
                else -> null
            }
        }

        /** An SVG `transform` list as a matrix. */
        private fun transform(value: String): Matrix {
            val m = Matrix()
            for (match in Regex("""(\w+)\s*\(([^)]*)\)""").findAll(value)) {
                val n = numbers(match.groupValues[2])
                val step = Matrix()
                when (match.groupValues[1]) {
                    "translate" -> step.setTranslate(n.getOrElse(0) { 0f }, n.getOrElse(1) { 0f })
                    "scale" -> step.setScale(n.getOrElse(0) { 1f }, n.getOrElse(1) { n.getOrElse(0) { 1f } })
                    "rotate" -> step.setRotate(n.getOrElse(0) { 0f }, n.getOrElse(1) { 0f }, n.getOrElse(2) { 0f })
                    "matrix" -> if (n.size == 6) {
                        step.setValues(floatArrayOf(n[0], n[2], n[4], n[1], n[3], n[5], 0f, 0f, 1f))
                    }
                    "skewX" -> step.setSkew(Math.tan(Math.toRadians(n.getOrElse(0) { 0f }.toDouble())).toFloat(), 0f)
                    "skewY" -> step.setSkew(0f, Math.tan(Math.toRadians(n.getOrElse(0) { 0f }.toDouble())).toFloat())
                }
                m.preConcat(step)
            }
            return m
        }

        private fun Matrix.scaleFactor(): Float {
            val v = FloatArray(9).also(::getValues)
            return kotlin.math.sqrt(kotlin.math.abs(v[0] * v[4] - v[1] * v[3]))
        }
    }
}

/** A theme icon as a Drawable: an SVG drawn in the tint color, or a picture drawn as it is. */
class KiwiIconDrawable private constructor(
    private val svg: KiwiSvg?,
    private val bitmap: Bitmap?,
    private val sizePx: Int,
) : Drawable() {
    constructor(svg: KiwiSvg, sizePx: Int) : this(svg, null, sizePx)
    constructor(bitmap: Bitmap, sizePx: Int) : this(null, bitmap, sizePx)

    private var tints: ColorStateList? = null
    private var tint = android.graphics.Color.BLACK
    private var alphaValue = 255
    private var filter: ColorFilter? = null
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    override fun draw(canvas: Canvas) {
        svg?.draw(canvas, bounds, tint, alphaValue, filter)
        bitmap?.let { b ->
            // A picture icon keeps its own colors, like a PNG list-style-image on desktop.
            val scale = min(bounds.width().toFloat() / b.width, bounds.height().toFloat() / b.height)
            val w = b.width * scale
            val h = b.height * scale
            val left = bounds.left + (bounds.width() - w) / 2f
            val top = bounds.top + (bounds.height() - h) / 2f
            bitmapPaint.alpha = alphaValue
            bitmapPaint.colorFilter = filter
            canvas.drawBitmap(b, null, RectF(left, top, left + w, top + h), bitmapPaint)
        }
    }

    override fun setTintList(tint: ColorStateList?) {
        tints = tint
        updateTint()
    }

    override fun setTintMode(tintMode: PorterDuff.Mode?) = Unit

    override fun isStateful(): Boolean = tints?.isStateful == true

    override fun onStateChange(state: IntArray): Boolean = updateTint()

    private fun updateTint(): Boolean {
        val next = tints?.getColorForState(state, tints?.defaultColor ?: tint) ?: android.graphics.Color.BLACK
        if (next == tint) return false
        tint = next
        invalidateSelf()
        return true
    }

    override fun setAlpha(alpha: Int) {
        alphaValue = alpha
        invalidateSelf()
    }

    override fun getAlpha(): Int = alphaValue

    override fun setColorFilter(colorFilter: ColorFilter?) {
        // A tint applied as a filter (some callers do) colors only the SVG's theme-colored parts.
        if (colorFilter is PorterDuffColorFilter && svg != null) {
            filter = null
        } else {
            filter = colorFilter
        }
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getIntrinsicWidth(): Int = sizePx

    override fun getIntrinsicHeight(): Int = sizePx
}
