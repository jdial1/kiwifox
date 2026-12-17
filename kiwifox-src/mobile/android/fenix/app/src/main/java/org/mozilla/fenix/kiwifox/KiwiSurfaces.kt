/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.kiwifox

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RippleConfiguration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import mozilla.components.compose.base.theme.KiwiHeader
import mozilla.components.compose.base.theme.KiwiStyles
import mozilla.components.compose.base.theme.LocalKiwiDark
import mozilla.components.compose.base.theme.LocalKiwiStatusBarHeight
import mozilla.components.compose.base.theme.drawKiwiWallpaper

/**
 * Desktop theme surfaces that Fenix draws with the same Material roles as the toolbar: the new tab
 * page (desktop `ntp_*`) and menus / the address bar dropdown (desktop `popup*`). Each scope re-themes
 * its content with those colors; with no theme, in private mode, or for a theme without the roles
 * (KiwiFox's own themes) the content keeps the surrounding colors.
 */
object KiwiSurfaces {
    private const val HIGHLIGHT_RIPPLE_ALPHA = 0.6f
    private const val UNSELECTED_TAB_TINT = 0.08f

    /** Provides the KiwiFox mode to everything under FirefoxTheme (called by the patched FirefoxTheme). */
    @Composable
    fun ProvideMode(dark: Boolean?, content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalKiwiDark provides dark, content = content)
    }

    @Composable
    @ReadOnlyComposable
    private fun roles(): Map<String, Int>? {
        val dark = LocalKiwiDark.current ?: return null
        val theme = KiwiThemeManager.current ?: return null
        return KiwiPalette.complete(if (dark) theme.dark else theme.light)
    }

    /** The status bar color KiwiThemeManager.applyToActivity uses: desktop `frame`, or [default]. */
    @Composable
    fun statusBarColor(default: Color): Color =
        KiwiStyles.chrome()?.header?.statusBar ?: roles()?.get("frame")?.let(::Color) ?: default

    /** The new tab page background, or null to keep Firefox's. */
    @Composable
    fun homeBackground(): Color? = roles()?.let { r -> (r["ntpBackground"] ?: r["background"])?.let(::Color) }

    /**
     * Paints the new tab page background behind the homepage (under any user wallpaper). For image
     * themes it is the theme's image fitted to the screen width below the toolbar, tiled down when it
     * repeats, else fading into a soft fill in its colors (Style: "Artwork behind the homepage").
     */
    @Composable
    fun HomeBackground() {
        KiwiWallpaper.currentPhoto()?.let { photo ->
            PhotoBackground(photo, homeBackground() ?: MaterialTheme.colorScheme.surface)
            return
        }
        KiwiWallpaper.currentLive()?.let { live ->
            val scrim = homeBackground() ?: MaterialTheme.colorScheme.surface
            Box(modifier = Modifier.fillMaxSize().clipToBounds()) {
                LiveWallpaperCanvas(live, Modifier.fillMaxSize())
                Box(modifier = Modifier.fillMaxSize().background(scrim.copy(alpha = KiwiWallpaper.dim)))
            }
            return
        }
        val color = homeBackground() ?: return
        val header = KiwiStyles.chrome()?.header
            ?.takeIf { it.wallpaper && it.hasPicture && KiwiWallpaper.showsThemeArtwork() }
        if (header == null) {
            Box(modifier = Modifier.fillMaxSize().background(color))
            return
        }
        val density = LocalDensity.current
        val statusBarPx = LocalKiwiStatusBarHeight.current?.let { with(density) { it.toPx() } }
            ?: WindowInsets.statusBars.getTop(density).toFloat()
        val headerPx = statusBarPx + with(density) { KiwiHeader.TOOLBAR_HEIGHT.toPx() }
        val windowPx = LocalWindowInfo.current.containerSize.height.toFloat()
        var top by remember { mutableFloatStateOf(0f) }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(color)
                .onGloballyPositioned { top = it.positionInWindow().y }
                .clipToBounds()
                .drawBehind { drawKiwiWallpaper(header, top, headerPx, maxOf(windowPx, size.height + top)) },
        )
    }

    /** True when the user's homepage photo replaces Firefox's own wallpaper layer. */
    fun hidesFirefoxWallpaper(): Boolean = KiwiWallpaper.currentPhoto() != null || KiwiWallpaper.currentLive() != null

    /**
     * The user's homepage photo (Settings > Customize > Homepage wallpaper), cropped to fill the homepage,
     * under a veil of the page color ([scrim]) at the chosen dim so the theme's homepage text stays readable.
     */
    @Composable
    private fun PhotoBackground(photo: ImageBitmap, scrim: Color) {
        Box(modifier = Modifier.fillMaxSize().clipToBounds()) {
            Image(
                bitmap = photo,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(modifier = Modifier.fillMaxSize().background(scrim.copy(alpha = KiwiWallpaper.dim)))
        }
    }

    /** Homepage content in the new tab page colors: `ntp_background`, `ntp_text`, `ntp_card_background`. */
    @Composable
    fun HomeScope(content: @Composable () -> Unit) {
        val r = roles()
        val background = r?.get("ntpBackground")?.let(::Color)
        if (r == null || background == null) {
            content()
            return
        }
        val text = Color(r.getValue("ntpText"))
        val card = r["ntpCard"]?.let(::Color) ?: background
        // Fenix's homepage cards, tiles, pill buttons and search bar use surfaceBright and the
        // surfaceContainer roles; desktop draws those (top sites, search box) in ntp_card_background.
        val scheme = MaterialTheme.colorScheme.copy(
            background = background,
            surface = background,
            surfaceDim = background,
            surfaceBright = card,
            surfaceContainerLowest = card,
            surfaceContainerLow = card,
            surfaceContainer = card,
            surfaceContainerHigh = card,
            surfaceContainerHighest = card,
            onBackground = text,
            onSurface = text,
            onSurfaceVariant = Color(KiwiPalette.secondaryText(text.toArgb(), background.toArgb())),
            primary = Color(readableAccent(MaterialTheme.colorScheme.primary, listOf(background, card))),
        )
        MaterialTheme(colorScheme = scheme, content = content)
    }

    /** [accent] if it stands out from [backgrounds] (3:1), else moved toward black or white until it does. */
    private fun readableAccent(accent: Color, backgrounds: List<Color>): Int =
        KiwiPalette.readable(accent.toArgb(), backgrounds.map { it.toArgb() }, KiwiPalette.UI_CONTRAST)

    /**
     * The tab tray in desktop's tab strip colors: the strip (`frame`) as the background, unselected tabs
     * as a light tint of their text over it (desktop's hovered tab), the selected tab in `tab_selected` /
     * `tab_text`, and `tab_line` as the accent (selection border, highlights).
     */
    @Composable
    fun TabsScope(content: @Composable () -> Unit) {
        val r = roles()
        val strip = r?.get("frame")?.let(::Color)
        val selected = r?.get("tabSelected")?.let(::Color)
        if (r == null || strip == null || selected == null) {
            content()
            return
        }
        val stripText = Color(r.getValue("tabBackgroundText"))
        val selectedText = Color(r.getValue("tabText"))
        val unselected = stripText.copy(alpha = UNSELECTED_TAB_TINT).compositeOver(strip)
        val line = r["tabLine"]?.let(::Color)
        val base = MaterialTheme.colorScheme
        val scheme = base.copy(
            background = strip,
            surface = strip,
            surfaceDim = strip,
            surfaceContainerLowest = strip,
            surfaceContainerLow = strip,
            surfaceContainer = strip,
            surfaceBright = unselected,
            surfaceContainerHigh = unselected,
            surfaceContainerHighest = unselected,
            primaryContainer = selected,
            secondaryContainer = selected,
            onPrimaryContainer = selectedText,
            onSecondaryContainer = selectedText,
            onBackground = stripText,
            onSurface = stripText,
            onSurfaceVariant = Color(KiwiPalette.secondaryText(stripText.toArgb(), strip.toArgb())),
            secondary = Color(readableAccent(line ?: stripText, listOf(strip))),
            primary = Color(readableAccent(line ?: base.primary, listOf(strip))),
        )
        MaterialTheme(colorScheme = scheme, content = content)
    }

    /**
     * The outline of the selected tab in the tab tray: the tray's accent (TabsScope's primary: `tab_line`,
     * else the theme's primary, readable on the strip) in place of Firefox's purple gradient.
     */
    @Composable
    @ReadOnlyComposable
    fun tabOutline(default: Brush): Brush =
        if (roles() != null) SolidColor(MaterialTheme.colorScheme.primary) else default

    /** The menu / dropdown background, or [default]. */
    @Composable
    fun popupBackground(default: Color): Color = roles()?.get("popup")?.let(::Color) ?: default

    /**
     * Menus and the address bar dropdown in the theme's popup colors: `popup`, `popup_text`,
     * `popup_border`, and `popup_highlight` for grouped rows and for the pressed / hovered / focused
     * state of items (desktop shows it on the hovered or keyboard-selected row).
     */
    @Composable
    fun PopupScope(content: @Composable () -> Unit) {
        val r = roles()
        val popup = r?.get("popup")?.let(::Color)
        if (r == null || popup == null) {
            content()
            return
        }
        val text = Color(r.getValue("popupText"))
        val highlight = r["popupHighlight"]?.let(::Color) ?: popup
        val border = r["popupBorder"]?.let(::Color)
        val base = MaterialTheme.colorScheme
        val scheme = base.copy(
            background = popup,
            surface = popup,
            surfaceBright = popup,
            surfaceDim = popup,
            surfaceContainerLowest = popup,
            surfaceContainerLow = popup,
            surfaceContainer = popup,
            surfaceContainerHigh = highlight,
            surfaceContainerHighest = highlight,
            onBackground = text,
            onSurface = text,
            onSurfaceVariant = Color(KiwiPalette.secondaryText(text.toArgb(), popup.toArgb())),
            outline = border ?: base.outline,
            outlineVariant = border ?: base.outlineVariant,
            primary = Color(readableAccent(base.primary, listOf(popup, highlight))),
        )
        val ripple = RippleConfiguration(
            color = highlight,
            rippleAlpha = RippleAlpha(
                draggedAlpha = HIGHLIGHT_RIPPLE_ALPHA,
                focusedAlpha = HIGHLIGHT_RIPPLE_ALPHA,
                hoveredAlpha = HIGHLIGHT_RIPPLE_ALPHA,
                pressedAlpha = HIGHLIGHT_RIPPLE_ALPHA,
            ),
        )
        MaterialTheme(colorScheme = scheme) {
            CompositionLocalProvider(LocalRippleConfiguration provides ripple, content = content)
        }
    }
}
