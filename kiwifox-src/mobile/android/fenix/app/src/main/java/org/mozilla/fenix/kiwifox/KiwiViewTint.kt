/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.kiwifox

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableContainer
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.webkit.WebView
import android.widget.CompoundButton
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.compose.ui.platform.AbstractComposeView
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.shape.MaterialShapeDrawable
import java.util.WeakHashMap

/**
 * Carries the selected theme into Firefox's View screens, dialogs and popups, which no Compose theme
 * reaches and which only bundled themes could recolor through prebuilt resource overlays.
 *
 * Firefox draws those from its theme attributes (`colorSurface`, `colorOnSurface`, `colorPrimary`,
 * `layer2`, ...). The stock value of each attribute is read from the activity's theme and mapped to the
 * same role in the theme's completed palette ([KiwiPalette]); a view tree is then walked and every color
 * that is one of those stock values is replaced, keeping its alpha (disabled text, pressed fills). Two
 * maps keep backgrounds and text apart, so stock white page and stock white button text don't collide.
 *
 * Reached: every fragment ([KiwiSettingsTint] registers the callbacks), the items of every list as they
 * are bound, and every dialog, bottom sheet, menu and popup window ([KiwiWindows] sees each window as it
 * is added). Compose content is skipped (FirefoxTheme already themes it), as is the web page.
 */
internal object KiwiViewTint {
    private class Maps(val palette: Map<String, Int>, val back: Map<Int, Int>, val front: Map<Int, Int>) {
        val both: Map<Int, Int> = back + front.filterKeys { it !in back }
    }

    /** Theme attribute (by name; `android:` for the platform's) -> palette role. Order matters: first wins. */
    private val BACK = listOf(
        "android:colorBackground" to "background", "colorSurface" to "surface", "colorSurfaceBright" to "surfaceBright",
        "colorSurfaceContainerLowest" to "surfaceContainerLowest", "colorSurfaceContainerLow" to "surfaceContainerLow",
        "colorSurfaceContainer" to "surfaceContainer", "colorSurfaceContainerHigh" to "surfaceContainerHigh",
        "colorSurfaceContainerHighest" to "surfaceContainerHighest", "layer2" to "surfaceContainerHighest",
        "android:colorBackgroundFloating" to "surfaceContainerHigh", "colorSurfaceVariant" to "surfaceVariant",
        "colorSurfaceDim" to "surfaceDim", "colorSurfaceDimVariant" to "surfaceDim",
        "colorSurfaceContainerSelected" to "secondaryContainer", "colorPrimary" to "primary",
        "colorPrimaryContainer" to "primaryContainer", "colorSecondaryContainer" to "secondaryContainer",
        "colorTertiaryContainer" to "tertiaryContainer", "colorSecondary" to "secondary", "colorTertiary" to "tertiary",
        "colorSurfaceInverse" to "inverseSurface", "colorOutlineVariant" to "outlineVariant",
        "colorSheetOutline" to "outlineVariant", "colorOutline" to "outline",
    )
    private val FRONT = listOf(
        "colorOnSurface" to "onSurface", "android:textColorPrimary" to "onSurface", "colorOnBackground" to "onBackground",
        "colorOnSurfaceVariant" to "onSurfaceVariant", "android:textColorSecondary" to "onSurfaceVariant",
        "colorPrimary" to "primary", "android:colorAccent" to "primary", "android:textColorLink" to "primary",
        "colorOnPrimary" to "onPrimary", "colorOnPrimaryContainer" to "onPrimaryContainer",
        "colorOnSecondaryContainer" to "onSecondaryContainer", "colorOnTertiaryContainer" to "onTertiaryContainer",
        "colorSecondary" to "secondary", "colorTertiary" to "tertiary", "colorOnSecondary" to "onSecondary",
        "colorOnSurfaceInverse" to "inverseOnSurface", "colorOutline" to "outline",
    )
    private val ANDROID_ATTRS = mapOf(
        "android:colorBackground" to android.R.attr.colorBackground,
        "android:colorBackgroundFloating" to android.R.attr.colorBackgroundFloating,
        "android:textColorPrimary" to android.R.attr.textColorPrimary,
        "android:textColorSecondary" to android.R.attr.textColorSecondary,
        "android:colorAccent" to android.R.attr.colorAccent,
        "android:textColorLink" to android.R.attr.textColorLink,
    )

    private const val RGB = 0xFFFFFF
    private const val ALPHA = -0x1000000
    private const val MAX_DEPTH = 6
    private const val OPAQUE_ALPHA = 0xF0

    private val maps = WeakHashMap<Activity, Maps>()
    private val applied = WeakHashMap<Any, HashMap<String, Any>>()
    private val watched = WeakHashMap<View, ViewTreeObserver.OnGlobalLayoutListener>()
    private val pending = WeakHashMap<View, Unit>()
    private val hookedLists = WeakHashMap<RecyclerView, Unit>()

    /** The theme's completed palette for this context's activity and mode, or null (no theme, private mode). */
    fun palette(context: Context): Map<String, Int>? {
        val activity = context.findKiwiActivity() ?: return null
        val private = runCatching { (activity as? org.mozilla.fenix.HomeActivity)?.let { it.browsingModeManager.mode.isPrivate } }
            .getOrNull() == true
        if (private) return null
        return KiwiThemeManager.rolesFor(activity)?.let(KiwiPalette::complete)
    }

    /** Tints [root] now and keeps it tinted while it lays out again (until it leaves the window). */
    fun watch(root: View) {
        tint(root)
        if (watched.containsKey(root)) return
        val listener = ViewTreeObserver.OnGlobalLayoutListener { schedule(root) }
        watched[root] = listener
        root.viewTreeObserver.addOnGlobalLayoutListener(listener)
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = schedule(root)

            override fun onViewDetachedFromWindow(v: View) {
                watched.remove(root)?.let { v.viewTreeObserver.removeOnGlobalLayoutListener(it) }
                v.removeOnAttachStateChangeListener(this)
            }
        })
    }

    private fun schedule(root: View) {
        if (pending.containsKey(root)) return
        pending[root] = Unit
        root.post {
            pending.remove(root)
            tint(root)
        }
    }

    /** Tints [root] and everything under it once. */
    fun tint(root: View) {
        val palette = palette(root.context) ?: return fontsOnly(root, 0)
        val activity = root.context.findKiwiActivity() ?: return
        val m = mapsFor(activity, palette)
        walk(root, m, 0)
    }

    private fun walk(view: View, m: Maps, depth: Int) {
        if (skip(view)) return
        runCatching { tintView(view, m) }
        if (view is RecyclerView && !hookedLists.containsKey(view)) {
            hookedLists[view] = Unit
            view.addOnChildAttachStateChangeListener(object : RecyclerView.OnChildAttachStateChangeListener {
                override fun onChildViewAttachedToWindow(child: View) = tint(child)

                override fun onChildViewDetachedFromWindow(child: View) = Unit
            })
        }
        if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i), m, depth + 1)
    }

    private fun skip(view: View): Boolean {
        if (view is AbstractComposeView || view is WebView) return true
        val name = view.javaClass.name
        return name.startsWith("org.mozilla.geckoview.") || name == "androidx.compose.ui.platform.AndroidComposeView"
    }

    @Suppress("CyclomaticComplexMethod")
    private fun tintView(v: View, m: Maps) {
        v.background?.let { tintDrawable(it.mutate(), m.back, 0) }
        v.backgroundTintList?.let { csl -> remapOnce(v, "bgTint", csl, m.back) { v.backgroundTintList = it } }
        if (v is MaterialCardView) {
            remapOnce(v, "card", v.cardBackgroundColor, m.back) { v.setCardBackgroundColor(it) }
            v.strokeColorStateList?.let { csl -> remapOnce(v, "cardStroke", csl, m.back) { v.setStrokeColor(it) } }
        }
        if (v is TextView) {
            remapOnce(v, "text", v.textColors, m.front) { v.setTextColor(it) }
            v.hintTextColors?.let { csl -> remapOnce(v, "hint", csl, m.front) { v.setHintTextColor(it) } }
            v.linkTextColors?.let { csl -> remapOnce(v, "link", csl, m.front) { v.setLinkTextColor(it) } }
            v.compoundDrawableTintList?.let { csl -> remapOnce(v, "compound", csl, m.front) { v.compoundDrawableTintList = it } }
        }
        if (v is MaterialButton) {
            v.iconTint?.let { csl -> remapOnce(v, "icon", csl, m.front) { v.iconTint = it } }
            v.strokeColor?.let { csl -> remapOnce(v, "stroke", csl, m.both) { v.strokeColor = it } }
        }
        if (v is CompoundButton) v.buttonTintList?.let { csl -> remapOnce(v, "button", csl, m.both) { v.buttonTintList = it } }
        if (v is SwitchCompat) {
            v.thumbTintList?.let { csl -> remapOnce(v, "thumb", csl, m.both) { v.thumbTintList = it } }
            v.trackTintList?.let { csl -> remapOnce(v, "track", csl, m.both) { v.trackTintList = it } }
        }
        if (v is ImageView) v.imageTintList?.let { csl -> remapOnce(v, "image", csl, m.front) { v.imageTintList = it } }
        if (v is ProgressBar) {
            v.progressTintList?.let { csl -> remapOnce(v, "progress", csl, m.front) { v.progressTintList = it } }
            v.indeterminateTintList?.let { csl -> remapOnce(v, "indeterminate", csl, m.front) { v.indeterminateTintList = it } }
        }
        // The style's font file (imported or a bundled coding font) on View text too, bold and italic kept.
        // System font families reach Views through the XML overlay (KiwiThemeManager.applyOverlay).
        if (v is TextView) applyFont(v)
        // Last: whatever color a text or icon ended up with, it must stand out from what is behind it.
        // Firefox also colors some views from plain color resources (not theme attributes), which the
        // maps above can't see: on a dark theme in light system mode those stayed black on black.
        if (v is TextView || v is ImageView) ensureContrast(v, m)
    }

    /** No theme colors (Firefox's own, or private mode): the style's font still reaches View text. */
    private fun fontsOnly(view: View, depth: Int) {
        if (depth == 0 && KiwiThemeManager.styleTypeface(view.context) == null) return
        if (skip(view)) return
        if (view is TextView) runCatching { applyFont(view) }
        if (view is ViewGroup) for (i in 0 until view.childCount) fontsOnly(view.getChildAt(i), depth + 1)
    }

    private fun applyFont(v: TextView) {
        val font = KiwiThemeManager.styleTypeface(v.context) ?: return
        val current = v.typeface
        if (applied[v]?.get("font") === current && current != null) return
        val style = current?.style ?: android.graphics.Typeface.NORMAL
        val typeface = android.graphics.Typeface.create(font, style)
        v.typeface = typeface
        mark(v, "font", v.typeface)
    }

    /** Moves a text or monochrome icon color that is too close to its background toward black or white. */
    private fun ensureContrast(v: View, m: Maps) {
        val back = backgroundBehind(v, m.palette) ?: return
        if (v is TextView) {
            val csl = v.textColors
            if (applied[v]?.get("text") === csl && applied[v]?.get("textBack") == back) return
            KiwiContrast.fix(csl, back)?.let { v.setTextColor(it) }
            mark(v, "text", v.textColors)
            mark(v, "textBack", back)
            return
        }
        if (v !is ImageView) return
        val tint = v.imageTintList
        if (tint != null) {
            if (applied[v]?.get("image") === tint && applied[v]?.get("imageBack") == back) return
            KiwiContrast.fix(tint, back)?.let { v.imageTintList = it }
        } else {
            val drawable = v.drawable ?: return
            if (applied[v]?.get("imageDrawable") === drawable && applied[v]?.get("imageBack") == back) return
            mark(v, "imageDrawable", drawable)
            // Photos, favicons and colorful logos are left alone: only single-color icons are tinted.
            val color = KiwiContrast.iconColor(drawable) ?: return
            val fixed = KiwiContrast.readable(color, back) ?: return
            v.imageTintList = ColorStateList.valueOf(fixed)
            mark(v, "imageDrawable", v.drawable)
        }
        mark(v, "image", v.imageTintList ?: return)
        mark(v, "imageBack", back)
    }

    /** The opaque color drawn behind [v]: the nearest solid background up its parents, else the page. */
    private fun backgroundBehind(v: View, palette: Map<String, Int>): Int? {
        var view: View? = if (v is TextView) v else v.parent as? View
        // A text view's own background (a chip, a badge) counts; an icon's own background is its ripple.
        if (v is TextView && v is MaterialButton) view = v
        while (view != null) {
            solidColor(view)?.let { return it }
            view = view.parent as? View
        }
        return palette["background"]?.let(KiwiPalette::opaque)
    }

    private fun solidColor(view: View): Int? {
        if (view is MaterialCardView) return view.cardBackgroundColor.defaultColor.takeIf(::isOpaque)
        val color = view.background?.let { colorOf(it, 0) } ?: return null
        val tint = view.backgroundTintList?.defaultColor
        return (tint ?: color).takeIf(::isOpaque)
    }

    private fun colorOf(d: Drawable, depth: Int): Int? {
        if (depth > MAX_DEPTH) return null
        return when (d) {
            is ColorDrawable -> d.color
            is GradientDrawable -> d.color?.defaultColor
            is MaterialShapeDrawable -> d.fillColor?.defaultColor
            is LayerDrawable -> (0 until d.numberOfLayers).firstNotNullOfOrNull { i ->
                d.getDrawable(i)?.takeIf { d.getId(i) != android.R.id.mask }?.let { colorOf(it, depth + 1) }?.takeIf(::isOpaque)
            }
            is DrawableWrapper -> d.drawable?.let { colorOf(it, depth + 1) }
            is DrawableContainer -> d.current.takeIf { it !== d }?.let { colorOf(it, depth + 1) }
            else -> null
        }
    }

    private fun isOpaque(color: Int) = (color ushr 24) >= OPAQUE_ALPHA

    private fun tintDrawable(d: Drawable, map: Map<Int, Int>, depth: Int) {
        if (depth > MAX_DEPTH) return
        when (d) {
            is ColorDrawable -> {
                val color = d.color
                if (applied[d]?.get("color") != color) {
                    map.mapColor(color)?.let {
                        d.setColor(it)
                        mark(d, "color", it)
                    }
                }
            }
            is GradientDrawable -> d.color?.let { csl -> remapOnce(d, "fill", csl, map) { d.setColor(it) } }
            is MaterialShapeDrawable -> {
                d.fillColor?.let { csl -> remapOnce(d, "fill", csl, map) { d.fillColor = it } }
                d.strokeColor?.let { csl -> remapOnce(d, "stroke", csl, map) { d.strokeColor = it } }
            }
            is LayerDrawable -> for (i in 0 until d.numberOfLayers) {
                if (d.getId(i) != android.R.id.mask) d.getDrawable(i)?.let { tintDrawable(it, map, depth + 1) }
            }
            is DrawableWrapper -> d.drawable?.let { tintDrawable(it, map, depth + 1) }
            is DrawableContainer -> d.current.takeIf { it !== d }?.let { tintDrawable(it, map, depth + 1) }
        }
    }

    /** Replaces [csl] through [map] once: a list KiwiFox set itself is not mapped again. */
    private inline fun remapOnce(owner: Any, prop: String, csl: ColorStateList, map: Map<Int, Int>, set: (ColorStateList) -> Unit) {
        if (applied[owner]?.get(prop) === csl) return
        val mapped = remap(csl, map) ?: return
        set(mapped)
        mark(owner, prop, mapped)
    }

    private fun mark(owner: Any, prop: String, value: Any) {
        applied.getOrPut(owner) { HashMap() }[prop] = value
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

    /** [csl] with every mapped color replaced (common states kept), or null when nothing maps. */
    private fun remap(csl: ColorStateList, map: Map<Int, Int>): ColorStateList? {
        if (!csl.isStateful) return map.mapColor(csl.defaultColor)?.let(ColorStateList::valueOf)
        var changed = false
        val colors = IntArray(STATE_SETS.size) { i ->
            val c = csl.getColorForState(QUERIES[i], csl.defaultColor)
            map.mapColor(c)?.also { changed = true } ?: c
        }
        return if (changed) ColorStateList(STATE_SETS, colors) else null
    }

    /** The palette color for a stock [color] (its alpha kept), or null when it isn't one or is unchanged. */
    private fun Map<Int, Int>.mapColor(color: Int): Int? {
        if (color and ALPHA == 0) return null
        val to = this[color and RGB] ?: return null
        val out = (color and ALPHA) or to
        return out.takeIf { it != color }
    }

    private fun mapsFor(activity: Activity, palette: Map<String, Int>): Maps {
        maps[activity]?.takeIf { it.palette === palette }?.let { return it }
        fun build(list: List<Pair<String, String>>): Map<Int, Int> {
            val out = LinkedHashMap<Int, Int>()
            for ((attrName, role) in list) {
                val to = palette[role] ?: continue
                val attr = ANDROID_ATTRS[attrName] ?: activity.resources.getIdentifier(attrName, "attr", activity.packageName)
                if (attr == 0) continue
                val stock = stockColor(activity, attr) ?: continue
                if (stock and ALPHA == 0) continue
                out.putIfAbsent(stock and RGB, to and RGB)
            }
            return out
        }
        return Maps(palette, build(BACK), build(FRONT)).also { maps[activity] = it }
    }

    private fun stockColor(context: Context, attr: Int): Int? {
        val a = context.obtainStyledAttributes(intArrayOf(attr))
        return try {
            if (a.hasValue(0)) a.getColor(0, 0) else null
        } catch (e: UnsupportedOperationException) {
            null
        } catch (e: android.content.res.Resources.NotFoundException) {
            null
        } finally {
            a.recycle()
        }
    }
}

/** The activity behind a (possibly wrapped) context, or null. */
internal fun Context.findKiwiActivity(): Activity? {
    var c: Context? = this
    while (c != null) {
        if (c is Activity) return c
        c = (c as? ContextWrapper)?.baseContext
    }
    return null
}
