/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.kiwifox

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mozilla.components.compose.base.theme.KiwiHeader
import mozilla.components.compose.base.theme.drawKiwiHeader
import mozilla.components.ui.icons.R as iconsR

/**
 * A small copy of the browser toolbar in a theme's colors, for the Toolbar themes list: the header
 * artwork (or bar color), the address field with the theme's color, corner radius and border, and the
 * home, tabs and menu buttons in the theme's icon color (its own icons when a userChrome.css theme has them).
 * It shows the mode the app is in now.
 */
@Composable
internal fun ThemeToolbarPreview(theme: KiwiTheme, modifier: Modifier = Modifier, compact: Boolean = false) {
    val context = LocalContext.current
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val roles = KiwiPalette.complete(if (dark) theme.dark else theme.light)
    fun role(key: String) = roles[key]?.let(::Color)

    val pack = KiwiIconPacks.selected(context)
    val loaded by produceState<Loaded?>(initialValue = null, theme.id, theme.converter, dark, pack) {
        value = withContext(Dispatchers.IO) { load(context, theme, if (dark) "dark" else "light", roles["frame"], pack) }
    }
    val header = loaded?.header
    val bar = role("surface") ?: MaterialTheme.colorScheme.surface
    val field = header?.field ?: role("surfaceContainerHighest") ?: MaterialTheme.colorScheme.surfaceContainerHighest
    val text = role("onSurface") ?: MaterialTheme.colorScheme.onSurface
    val icons = role("icons") ?: text
    val style = theme.style
    // The real field is 48 dp (fieldHeight) with fieldRadius; this one is 30 dp, so radii shrink with it.
    val fieldRadius: Dp = style.fieldRadius?.takeIf { it >= 0f }?.let { (it * FIELD_DP / REAL_FIELD_DP).dp }
        ?: (FIELD_DP / 2).dp
    val borderWidth = style.fieldBorderWidth ?: 0f
    val borderColor = role("fieldBorder")

    Row(
        // Compact: sized to its content, with an address field half as wide, to sit beside a list row's text.
        modifier = modifier
            .then(if (compact) Modifier else Modifier.fillMaxWidth())
            .height(PREVIEW_DP.dp)
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
            .drawBehind {
                if (header != null) {
                    // The toolbar's band of the header: below a status bar's worth of artwork.
                    val statusPx = STATUS_DP * density
                    drawKiwiHeader(header, statusPx, statusPx + size.height, statusPx + size.height * WINDOW_FACTOR)
                    drawRect(header.toolbar)
                } else {
                    drawRect(bar)
                }
            }
            .padding(horizontal = if (compact) 6.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp),
    ) {
        ToolbarIcon(loaded?.icons?.get("home"), iconsR.drawable.mozac_ic_home_24, icons)
        Row(
            modifier = Modifier
                .then(if (compact) Modifier.width(COMPACT_FIELD_DP.dp) else Modifier.weight(1f))
                .height(FIELD_DP.dp)
                .clip(RoundedCornerShape(fieldRadius))
                .background(field)
                .then(
                    if (borderWidth > 0f && borderColor != null) {
                        Modifier.border(borderWidth.coerceAtMost(2f).dp, borderColor, RoundedCornerShape(fieldRadius))
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = if (compact) 7.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp),
        ) {
            ToolbarIcon(loaded?.icons?.get("shield"), iconsR.drawable.mozac_ic_shield_checkmark_24, text, 14.dp)
            Text(
                "example.com",
                color = text,
                fontSize = if (compact) 10.sp else 12.sp,
                maxLines = 1,
                softWrap = false,
                overflow = androidx.compose.ui.text.style.TextOverflow.Clip,
            )
        }
        Box(
            modifier = Modifier
                .size(18.dp)
                .border(1.5.dp, icons, RoundedCornerShape(4.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text("1", color = icons, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        ToolbarIcon(loaded?.icons?.get("menu"), iconsR.drawable.mozac_ic_more_vertical_round_24, icons)
    }
}

@Composable
private fun ToolbarIcon(themeIcon: ImageBitmap?, fallback: Int, tint: Color, size: Dp = 18.dp) {
    if (themeIcon != null) {
        // Drawn once in the icon color (see [load]); a picture icon keeps its own colors.
        Image(themeIcon, contentDescription = null, modifier = Modifier.size(size))
    } else {
        Icon(painterResource(fallback), contentDescription = null, tint = tint, modifier = Modifier.size(size))
    }
}

private class Loaded(val header: KiwiHeader?, val icons: Map<String, ImageBitmap>)

private const val PREVIEW_DP = 44f
private const val FIELD_DP = 30f
private const val COMPACT_FIELD_DP = 92f
private const val REAL_FIELD_DP = 48f
private const val STATUS_DP = 24f
private const val WINDOW_FACTOR = 6f

/** The theme's header and the toolbar icons it gets with icon pack [pack] (in the icon color), off the main thread. */
private fun load(context: Context, theme: KiwiTheme, mode: String, frame: Int?, pack: String): Loaded {
    val header = theme.header[mode]?.let { runCatching { KiwiHeaderLoader.load(context, theme, it, frame) }.getOrNull() }
    val roles = KiwiPalette.complete(if (mode == "dark") theme.dark else theme.light)
    val tint = (roles["icons"] ?: roles["onSurface"])?.let { Color(it).toArgb() } ?: android.graphics.Color.BLACK
    return Loaded(header, KiwiIconPacks.render(context, pack, theme, tint, listOf("home", "menu", "shield")))
}
