/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.kiwifox

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mozilla.components.ui.icons.R as iconsR

/**
 * Toolbar icon packs, chosen apart from the theme (Settings > Customize > Toolbar themes > Icon pack):
 * - [FROM_THEME] (default): the selected theme's own icons (a userChrome.css theme's), else Firefox's;
 * - [FIREFOX]: always Firefox's own icons;
 * - `chrome`, `edge`, `brave`, `duckduckgo`, `rounded`, `phosphor`: bundled sets (assets/kiwifox/icons,
 *   see NOTICE.md there);
 * - `theme:<id>`: the icons of an installed theme, with any theme.
 * Icon files are named by key ([CssIconExtractor.BUTTONS]); [KiwiThemeIcons] hands them to the toolbar.
 */
object KiwiIconPacks {
    const val FROM_THEME = "theme"
    const val FIREFOX = "firefox"
    private const val THEME_PREFIX = "theme:"
    private const val ASSET_DIR = "kiwifox/icons"
    private const val PREFS = "kiwifox_icons"
    private const val KEY_PACK = "pack"

    class Pack(val id: String, val label: String, val summary: String)

    private val BUNDLED = listOf(
        Pack("chrome", "Chrome", "Material Symbols, as in Chrome"),
        Pack("edge", "Edge", "Fluent icons, as in Edge"),
        Pack("brave", "Brave", "Brave's own Leo icons"),
        Pack("duckduckgo", "DuckDuckGo", "DuckDuckGo's own icons"),
        Pack("rounded", "Rounded", "Material Symbols Rounded, the newer Android look"),
        Pack("phosphor", "Phosphor", "Phosphor's thin, even icons"),
    )

    /** Keys shown in the pack previews. */
    val PREVIEW_KEYS = listOf("back", "forward", "reload", "home", "menu")

    /** The chosen pack id, as Compose state. */
    var selected by mutableStateOf<String?>(null)
        private set

    fun selected(context: Context): String =
        selected ?: (prefs(context).getString(KEY_PACK, FROM_THEME) ?: FROM_THEME).also { selected = it }

    fun select(context: Context, id: String) {
        selected = id
        prefs(context).edit().putString(KEY_PACK, id).apply()
        KiwiThemeIcons.apply(context, KiwiThemeManager.current)
    }

    fun packs(themes: List<KiwiTheme>): List<Pack> =
        listOf(
            Pack(FROM_THEME, "From theme", "The theme's own icons; Chrome and Edge themes get their browser's set"),
            Pack(FIREFOX, "Firefox", "Firefox's own icons"),
        ) + BUNDLED + themes.filter { it.icons.isNotEmpty() }.map {
            Pack(THEME_PREFIX + it.id, it.name, "The ${it.name} theme's icons, with any theme")
        }

    /** The icon files of [packId] with [theme] selected: key -> (file name, bytes reader). */
    fun files(context: Context, packId: String, theme: KiwiTheme?): Map<String, Pair<String, () -> ByteArray?>> {
        fun ofTheme(t: KiwiTheme?) = t?.icons.orEmpty().mapValues { (_, file) ->
            file to { KiwiThemeManager.openThemeFile(context, t!!, file)?.use { it.readBytes() } }
        }
        return when {
            packId == FIREFOX -> emptyMap()
            packId == FROM_THEME -> ofTheme(theme).ifEmpty {
                browserPack(theme)?.let { files(context, it, theme) } ?: emptyMap()
            }
            packId.startsWith(THEME_PREFIX) ->
                ofTheme(KiwiThemeManager.themes.firstOrNull { it.id == packId.removePrefix(THEME_PREFIX) })
            else -> {
                val names = runCatching { context.assets.list("$ASSET_DIR/$packId") }.getOrNull().orEmpty()
                names.filter { it.endsWith(".svg") || it.endsWith(".png") }.associate { name ->
                    name.substringBeforeLast('.') to (name to { context.assets.open("$ASSET_DIR/$packId/$name").use { it.readBytes() } })
                }
            }
        }
    }

    /**
     * The bundled pack that matches a browser look-alike theme with no icons of its own: the bundled
     * Chrome and Edge themes and AMO's "Google Chrome Dark", "Microsoft Edge Light", "Edge Black".
     */
    fun browserPack(theme: KiwiTheme?): String? {
        val name = theme?.name?.trim()?.lowercase() ?: return null
        return BROWSER_NAMES.firstOrNull { (pattern, _) -> pattern.containsMatchIn(name) }?.second
    }

    private val BROWSER_NAMES = listOf(
        Regex("^(google\\s+)?chrome\\b") to "chrome",
        Regex("^(microsoft\\s+)?edge\\b") to "edge",
        Regex("^brave\\b") to "brave",
        Regex("^duck\\s*duck\\s*go\\b") to "duckduckgo",
    )

    /** One icon file as a Drawable of [sizePx], or null when it cannot be read. */
    fun drawable(name: String, bytes: ByteArray, sizePx: Int): Drawable? =
        if (name.endsWith(".svg")) {
            KiwiSvg.parse(String(bytes, Charsets.UTF_8))?.let { KiwiIconDrawable(it, sizePx) }
        } else {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { KiwiIconDrawable(it, sizePx) }
        }

    /** The pack's icons rendered in [tint] (pictures keep their colors), for previews. */
    fun render(context: Context, packId: String, theme: KiwiTheme?, tint: Int, keys: Collection<String>? = null): Map<String, ImageBitmap> {
        val px = (ICON_DP * context.resources.displayMetrics.density).toInt()
        val out = HashMap<String, ImageBitmap>()
        for ((key, file) in files(context, packId, theme)) {
            if (keys != null && key !in keys) continue
            val bytes = runCatching { file.second() }.getOrNull() ?: continue
            val d = drawable(file.first, bytes, px) ?: continue
            d.setTint(tint)
            d.setBounds(0, 0, px, px)
            val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
            d.draw(Canvas(bitmap))
            out[key] = bitmap.asImageBitmap()
        }
        return out
    }

    private const val ICON_DP = 24

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** The firefox icon for a key, for previews of packs that lack one. */
internal fun firefoxIcon(key: String): Int = when (key) {
    "back" -> iconsR.drawable.mozac_ic_back_24
    "forward" -> iconsR.drawable.mozac_ic_forward_24
    "reload" -> iconsR.drawable.mozac_ic_arrow_clockwise_24
    "home" -> iconsR.drawable.mozac_ic_home_24
    "shield" -> iconsR.drawable.mozac_ic_shield_checkmark_24
    else -> iconsR.drawable.mozac_ic_more_vertical_round_24
}

/** The two choices at the top of Toolbar themes: the theme, and the toolbar icon pack. */
@Composable
internal fun ThemeAndIconPickers(themes: List<KiwiTheme>, selected: KiwiTheme?, defaultName: String, onSelect: (KiwiTheme?) -> Unit) {
    val context = LocalContext.current
    val pack = KiwiIconPacks.selected(context)
    val packs = KiwiIconPacks.packs(themes)
    Column(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Picker(
            label = "Theme",
            value = selected?.name ?: defaultName,
            options = listOf<KiwiTheme?>(null) + themes,
            optionLabel = { it?.name ?: defaultName },
            onPick = onSelect,
            optionExtra = null,
        )
        Picker(
            label = "Icon pack",
            value = packs.firstOrNull { it.id == pack }?.label ?: "From theme",
            options = packs,
            optionLabel = { it.label },
            onPick = { KiwiIconPacks.select(context, it.id) },
            optionExtra = { p -> PackIcons(p.id, selected) },
            valueExtra = { PackIcons(pack, selected) },
        )
    }
}

@Composable
private fun <T> Picker(
    label: String,
    value: String,
    options: List<T>,
    optionLabel: (T) -> String,
    onPick: (T) -> Unit,
    optionExtra: (@Composable (T) -> Unit)?,
    valueExtra: (@Composable () -> Unit)? = null,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                .clickable { open = true }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            }
            valueExtra?.invoke()
            Text("  ▾", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(optionLabel(option)) },
                    trailingIcon = optionExtra?.let { extra -> { extra(option) } },
                    onClick = {
                        open = false
                        onPick(option)
                    },
                )
            }
        }
    }
}

/** A pack's back, forward, reload, home and menu icons in the text color (Firefox's where it has none). */
@Composable
private fun PackIcons(packId: String, theme: KiwiTheme?) {
    val context = LocalContext.current
    val tint = MaterialTheme.colorScheme.onSurface
    val icons by produceState<Map<String, ImageBitmap>>(emptyMap(), packId, theme?.id, tint) {
        value = withContext(Dispatchers.IO) {
            KiwiIconPacks.render(context, packId, theme, tint.toArgb(), KiwiIconPacks.PREVIEW_KEYS)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        for (key in KiwiIconPacks.PREVIEW_KEYS) {
            val icon = icons[key]
            if (icon != null) {
                Image(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            } else {
                Icon(painterResource(firefoxIcon(key)), contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
            }
        }
    }
}
