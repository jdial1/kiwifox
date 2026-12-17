/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.kiwifox

import android.content.Context
import android.graphics.BitmapFactory
import mozilla.components.compose.base.theme.KiwiIcons

/**
 * Loads the selected theme's toolbar icons ([KiwiTheme.icons]) and hands them to the toolbar through
 * [KiwiIcons]. SVG icons take the toolbar's icon color where the SVG says `context-fill`; pictures keep
 * their colors.
 */
object KiwiThemeIcons {
    private const val ICON_DP = 24
    private var loadedFor: Triple<String, String?, List<String>>? = null

    /** "svg", or the picture format ("png", "jpg", "webp", "gif"), when [bytes] is an icon KiwiFox can draw. */
    fun kind(bytes: ByteArray): String? {
        val head = String(bytes, 0, minOf(bytes.size, 512), Charsets.UTF_8).trimStart('﻿', ' ', '\n', '\r', '\t')
        if (head.startsWith("<svg") || head.startsWith("<?xml") || head.startsWith("<!--") || head.startsWith("<!DOCTYPE svg")) {
            return if (KiwiSvg.parse(String(bytes, Charsets.UTF_8)) != null) "svg" else null
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        return when (bounds.outMimeType) {
            "image/jpeg" -> "jpg"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            else -> "png"
        }
    }

    /** Points the toolbar at the chosen icon pack ([KiwiIconPacks]) for [theme], or at Firefox's own icons. */
    fun apply(context: Context, theme: KiwiTheme?) {
        val packId = KiwiIconPacks.selected(context)
        val files = KiwiIconPacks.files(context, packId, theme)
        val key = if (files.isEmpty()) null else Triple(packId, theme?.id, files.keys.sorted() + files.values.map { it.first })
        if (key == loadedFor) return
        loadedFor = key
        if (key == null) {
            if (KiwiIcons.provider != null) KiwiIcons.setProvider(null)
            return
        }
        val loaded = HashMap<String, Pair<String, ByteArray>>()
        for ((iconKey, file) in files) {
            val bytes = runCatching { file.second() }.getOrNull() ?: continue
            // Checked once here, so the toolbar never gets an icon that cannot be drawn.
            if (KiwiIconPacks.drawable(file.first, bytes, 1) != null) loaded[iconKey] = file.first to bytes
        }
        if (loaded.isEmpty()) {
            KiwiIcons.setProvider(null)
            return
        }
        KiwiIcons.setProvider { ctx, resourceName ->
            val iconKey = CssIconExtractor.RESOURCES[resourceName]
            val size = (ICON_DP * ctx.resources.displayMetrics.density).toInt()
            iconKey?.let { loaded[it] }?.let { (name, bytes) -> KiwiIconPacks.drawable(name, bytes, size) }
        }
    }
}
