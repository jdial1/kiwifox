/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.kiwifox

import java.util.WeakHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Completes a theme's roles (one mode) into a full, readable palette for the whole app.
 *
 * A theme sets a few colors (an AMO theme: toolbar, field, text and some accents); Firefox's screens,
 * dialogs, menus and buttons read about thirty Material roles. Roles the theme leaves unset are derived
 * from its background, text and accent instead of keeping Firefox's stock colors, so no screen shows a
 * stock surface or a stock purple button inside a themed app. Every text role is checked against the
 * surfaces it is drawn on (WCAG contrast, [TEXT_CONTRAST]); accents and outlines against [UI_CONTRAST].
 * A theme color that fails is moved toward black or white until it passes; one that passes is kept.
 *
 * Pure color math on ARGB ints: the Compose color scheme ([KiwiTheme.apply]), the Compose scopes
 * ([KiwiSurfaces]) and the View screens, dialogs and popups ([KiwiViewTint]) all read this one result.
 */
internal object KiwiPalette {
    /** WCAG AA for body text. */
    const val TEXT_CONTRAST = 4.5

    /** WCAG AA for UI components and large text: accents, switches, outlines. */
    const val UI_CONTRAST = 3.0

    private const val BLACK = -0x1000000
    private const val WHITE = -0x1
    private const val STEPS = 20

    private val cache = WeakHashMap<Map<String, Int>, Map<String, Int>>()

    /** The completed palette of [theme] (cached per roles map). Empty input stays empty. */
    fun complete(theme: Map<String, Int>): Map<String, Int> = synchronized(cache) {
        cache.getOrPut(theme) { build(theme) }
    }

    @Suppress("LongMethod", "CyclomaticComplexMethod")
    private fun build(theme: Map<String, Int>): Map<String, Int> {
        val base = theme["background"] ?: theme["surface"] ?: return theme
        var background = opaque(base)
        var surface = opaque(theme["surface"] ?: background)
        val out = LinkedHashMap(theme)
        val own = HashSet(theme.keys)
        fun fill(role: String, value: Int) {
            if (role !in own) out[role] = value
        }

        // Text: the theme's, if it reads on the page; else the nearest readable color.
        val textRaw = theme["onSurface"] ?: theme["onBackground"] ?: best(surface)
        // A mid-tone page on which no text color reaches 4.5:1 (on the page and its cards): the page is
        // moved, a little at a time, away from the text until the text reads.
        val text0 = readable(textRaw, listOf(surface, background, mix(surface, textRaw, 0.14)), TEXT_CONTRAST)
        // The theme's own card color (an AMO field color) on the other side of the page (a white field on
        // a mid-blue toolbar): one text color can't read on both, so the cards are made from the page.
        theme["surfaceContainerHighest"]?.let(::opaque)?.let { card ->
            if (contrast(text0, card) < TEXT_CONTRAST) {
                for (role in CARD_ROLES) {
                    own.remove(role)
                    out.remove(role)
                }
            }
        }
        fun textFits(s: Int, b: Int) = minContrast(text0, listOf(s, b, mix(s, text0, 0.14))) >= TEXT_CONTRAST
        if (!textFits(surface, background)) {
            val away = if (luminance(text0) > 0.5) BLACK else WHITE
            for (i in 1..STEPS) {
                val s = mix(surface, away, i * PAGE_STEP)
                val b = mix(background, away, i * PAGE_STEP)
                if (textFits(s, b) || i == STEPS) {
                    surface = s
                    background = b
                    out["surface"] = s
                    out["background"] = b
                    break
                }
            }
        }
        val darkPage = luminance(surface) < LIGHT_PAGE

        // Surfaces: the containers step away from the page toward the text color, as Material's do.
        fill("background", background)
        fill("surface", surface)
        fill("surfaceBright", surface)
        fill("surfaceContainerLowest", surface)
        fill("surfaceContainerLow", mix(surface, textRaw, 0.03))
        fill("surfaceContainer", mix(surface, textRaw, 0.06))
        fill("surfaceContainerHigh", mix(surface, textRaw, 0.10))
        fill("surfaceContainerHighest", mix(surface, textRaw, 0.14))
        fill("surfaceVariant", out.getValue("surfaceContainerHighest"))
        fill("surfaceDim", if (darkPage) surface else mix(surface, BLACK, 0.08))
        val surfaces = listOf("surface", "surfaceBright", "surfaceContainerLowest", "surfaceContainerLow", "surfaceContainer",
            "surfaceContainerHigh", "surfaceContainerHighest", "surfaceVariant", "background")
            .map { opaque(out.getValue(it)) }

        // Text reads on the page, on the background and on the theme's own field color (cards, inputs,
        // the address field): where no color reaches 4.5:1 on all of them, black or white, whichever is best.
        val textBases = listOf(surface, background, opaque(out.getValue("surfaceContainerHighest")))
        val text = readable(textRaw, textBases, TEXT_CONTRAST)
        out["onSurface"] = text
        out["onBackground"] = readable(theme["onBackground"] ?: text, textBases, TEXT_CONTRAST)
        out["onSurfaceVariant"] = readable(theme["onSurfaceVariant"] ?: mix(text, surface, 0.22), textBases, TEXT_CONTRAST)
        fill("outline", readable(mix(surface, text, 0.55), listOf(surface), UI_CONTRAST))
        fill("outlineVariant", mix(surface, text, 0.2))

        // Accent: the first theme accent that stands out from the page, else the closest one made to.
        val candidates = listOfNotNull(
            theme["primary"], theme["tertiary"], theme["fieldBorderFocus"], theme["tabLine"], theme["icons"],
            theme["iconsAttention"], theme["secondary"],
        ).map(::opaque)
        val accent = candidates.firstOrNull { minContrast(it, surfaces.take(2)) >= UI_CONTRAST }
            ?: candidates.firstOrNull()?.let { readable(it, surfaces.take(2), UI_CONTRAST) }
            ?: text
        val themePrimary = theme["primary"]?.let(::opaque)?.takeIf { minContrast(it, surfaces.take(2)) >= UI_CONTRAST }
        out["primary"] = themePrimary ?: accent
        val primary = out.getValue("primary")
        out["onPrimary"] = readable(theme["onPrimary"] ?: best(primary), listOf(primary), TEXT_CONTRAST)
        fill("primaryContainer", mix(surface, primary, 0.3))
        out["onPrimaryContainer"] = readable(theme["onPrimaryContainer"] ?: text, listOf(out.getValue("primaryContainer")), TEXT_CONTRAST)

        out["secondary"] = readable(theme["secondary"]?.let(::opaque) ?: primary, surfaces.take(2), UI_CONTRAST)
        out["onSecondary"] = readable(theme["onSecondary"] ?: best(out.getValue("secondary")), listOf(out.getValue("secondary")), TEXT_CONTRAST)
        fill("secondaryContainer", mix(surface, out.getValue("secondary"), 0.22))
        out["onSecondaryContainer"] = readable(theme["onSecondaryContainer"] ?: text, listOf(out.getValue("secondaryContainer")), TEXT_CONTRAST)

        out["tertiary"] = readable(theme["tertiary"]?.let(::opaque) ?: primary, surfaces.take(2), UI_CONTRAST)
        out["onTertiary"] = readable(theme["onTertiary"] ?: best(out.getValue("tertiary")), listOf(out.getValue("tertiary")), TEXT_CONTRAST)
        fill("tertiaryContainer", mix(surface, out.getValue("tertiary"), 0.3))
        out["onTertiaryContainer"] = readable(theme["onTertiaryContainer"] ?: text, listOf(out.getValue("tertiaryContainer")), TEXT_CONTRAST)
        fill("surfaceTint", primary)

        // Snackbars and tooltips: the page inverted.
        fill("inverseSurface", text)
        out["inverseOnSurface"] = readable(theme["inverseOnSurface"] ?: surface, listOf(out.getValue("inverseSurface")), TEXT_CONTRAST)

        // Desktop surfaces with their own text colors: menus and dropdown, new tab page, tab strip.
        pair(out, "popup", "popupText")
        pair(out, "popupHighlight", "popupHighlightText", fallbackText = out["popupText"])
        pair(out, "ntpBackground", "ntpText")
        out["ntpCard"]?.let { card -> out["ntpText"]?.let { out["ntpText"] = readable(it, listOf(opaque(card), opaque(out["ntpBackground"] ?: card)), TEXT_CONTRAST) } }
        pair(out, "tabSelected", "tabText")
        pair(out, "frame", "tabBackgroundText")
        out["fieldFocus"]?.let { field -> out["fieldTextFocus"]?.let { out["fieldTextFocus"] = readable(it, listOf(opaque(field)), TEXT_CONTRAST) } }
        return out
    }

    private const val LIGHT_PAGE = 0.18
    private const val PAGE_STEP = 0.02
    private val CARD_ROLES = listOf(
        "surfaceContainerLowest", "surfaceContainerLow", "surfaceContainer", "surfaceContainerHigh",
        "surfaceContainerHighest", "surfaceVariant",
    )

    private fun pair(out: MutableMap<String, Int>, back: String, front: String, fallbackText: Int? = null) {
        val b = out[back]?.let(::opaque) ?: return
        out[front] = readable(out[front] ?: fallbackText ?: best(b), listOf(b), TEXT_CONTRAST)
    }

    /** Secondary text on [background]: [text] faded toward the background, but never below [TEXT_CONTRAST]. */
    fun secondaryText(text: Int, background: Int): Int =
        readable(mix(text, opaque(background), 0.22), listOf(opaque(background)), TEXT_CONTRAST)

    /** [color] if it reads on every one of [backgrounds] at [minimum]; else moved toward black or white until it does. */
    fun readable(color: Int, backgrounds: List<Int>, minimum: Double): Int {
        val c = opaque(color)
        if (backgrounds.isEmpty() || minContrast(c, backgrounds) >= minimum) return c
        val target = if (minContrast(BLACK, backgrounds) >= minContrast(WHITE, backgrounds)) BLACK else WHITE
        for (i in 1..STEPS) {
            val candidate = mix(c, target, i.toDouble() / STEPS)
            if (minContrast(candidate, backgrounds) >= minimum) return candidate
        }
        return target
    }

    /** Black or white, whichever reads better on [background]. */
    fun best(background: Int): Int = if (contrast(BLACK, background) >= contrast(WHITE, background)) BLACK else WHITE

    /** True when dark content (text, system bar icons) reads better than light on [background]. */
    fun prefersDarkContent(background: Int): Boolean = best(opaque(background)) == BLACK

    fun minContrast(color: Int, backgrounds: List<Int>): Double = backgrounds.minOf { contrast(color, it) }

    /** WCAG contrast ratio of two colors (alpha ignored). */
    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    fun luminance(argb: Int): Double {
        fun channel(c: Int): Double {
            val v = c / 255.0
            return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(argb shr 16 and 0xFF) + 0.7152 * channel(argb shr 8 and 0xFF) + 0.0722 * channel(argb and 0xFF)
    }

    /** [a] moved by [t] (0..1) toward [b], opaque. */
    fun mix(a: Int, b: Int, t: Double): Int {
        fun ch(shift: Int): Int {
            val x = a shr shift and 0xFF
            val y = b shr shift and 0xFF
            return (x + (y - x) * t).toInt().coerceIn(0, 0xFF)
        }
        return BLACK or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    fun opaque(argb: Int): Int = argb or BLACK
}
