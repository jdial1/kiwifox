/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.kiwifox

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.mozilla.fenix.R
import org.mozilla.fenix.e2e.SystemInsetsPaddedFragment
import org.mozilla.fenix.ext.showToolbar
import org.mozilla.fenix.theme.FirefoxTheme
import java.io.File
import kotlin.math.max

/**
 * The homepage wallpaper (Settings > Customize > Homepage wallpaper): the theme's artwork (KiwiFox's
 * default: an image theme's header picture continues down the homepage), a photo the user picks, or the
 * theme's plain new tab page color. [KiwiSurfaces.HomeBackground] draws it. The photo replaces Firefox's own
 * wallpaper; with the other two, a wallpaper chosen in Firefox's Wallpapers screen still draws on top.
 */
object KiwiWallpaper {
    const val SETTINGS_KEY = "kiwifox_wallpaper"
    internal const val SCREEN_TITLE = "Homepage wallpaper"

    private const val PREFS = "kiwifox_wallpaper"
    private const val KEY_MODE = "mode"
    private const val KEY_DIM = "dim"
    private const val KEY_LIVE = "live"
    private const val KEY_ZOOM = "zoom"
    private const val KEY_HIDE_LOGO = "hide_logo"
    private const val KEY_PRIVATE_IN_TOOLBAR = "private_in_toolbar"
    private const val PHOTO_FILE = "kiwifox/wallpaper.webp"
    private const val DEFAULT_DIM = 0.35f
    private const val MAX_DIM = 0.8f
    private const val WEBP_QUALITY = 90

    enum class Mode(val label: String, val summary: String) {
        THEME("Theme artwork", "Image themes continue their header picture down the homepage"),
        PHOTO("Your photo", "A picture from this phone, behind the homepage"),
        PLAIN("Plain color", "The theme's new tab page color, no picture"),
        LIVE("Live wallpaper", "A looping animation, chosen below"),
    }

    /** The chosen live wallpaper, used in [Mode.LIVE]. */
    var live by mutableStateOf(KiwiLiveWallpaper.NIGHT_KITCHEN)
        private set

    /** The live wallpaper to draw, or null when the mode is not [Mode.LIVE]. */
    fun currentLive(): KiwiLiveWallpaper? = live.takeIf { mode == Mode.LIVE }

    fun setLive(context: Context, value: KiwiLiveWallpaper) {
        live = value
        prefs(context).edit().putString(KEY_LIVE, value.name).apply()
        setMode(context, Mode.LIVE)
    }

    /** The chosen mode and dim, as Compose state so the homepage redraws when they change. */
    var mode by mutableStateOf<Mode?>(null)
        private set
    var dim by mutableFloatStateOf(DEFAULT_DIM)
        private set

    /** The live wallpaper's size: 0 fits the whole loop on the screen, 1 fills the screen (crops the sides). */
    var zoom by mutableFloatStateOf(0f)
        private set

    /** Hide the Firefox logo and wordmark in the middle of the homepage (HomepageHeader patch). */
    var hideLogo by mutableStateOf(false)
        private set

    /**
     * Show the private browsing button in the top bar (home BrowserToolbarMiddleware patch) in place of the
     * homepage's own button (HomepageHeader patch).
     */
    var privateInToolbar by mutableStateOf(false)
        private set

    /** The photo, decoded once at screen size. */
    var photo by mutableStateOf<ImageBitmap?>(null)
        private set
    private var loaded = false

    /** Reads the settings and the photo (once per process). Called from KiwiThemeManager.ensureLoaded. */
    fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        val p = prefs(context)
        mode = p.getString(KEY_MODE, null)?.let { runCatching { Mode.valueOf(it) }.getOrNull() } ?: Mode.THEME
        dim = p.getFloat(KEY_DIM, DEFAULT_DIM)
        zoom = p.getFloat(KEY_ZOOM, 0f)
        hideLogo = p.getBoolean(KEY_HIDE_LOGO, false)
        privateInToolbar = p.getBoolean(KEY_PRIVATE_IN_TOOLBAR, false)
        live = p.getString(KEY_LIVE, null)?.let { runCatching { KiwiLiveWallpaper.valueOf(it) }.getOrNull() }
            ?: KiwiLiveWallpaper.NIGHT_KITCHEN
        if (mode == Mode.PHOTO) photo = readPhoto(context)
    }

    /** Whether the theme's header artwork may fill the homepage. */
    fun showsThemeArtwork(): Boolean = (mode ?: Mode.THEME) == Mode.THEME

    /** The photo to draw, or null when the mode is not [Mode.PHOTO] or no photo is stored. */
    fun currentPhoto(): ImageBitmap? = photo.takeIf { mode == Mode.PHOTO }

    fun setMode(context: Context, value: Mode) {
        mode = value
        prefs(context).edit().putString(KEY_MODE, value.name).apply()
        if (value == Mode.PHOTO && photo == null) photo = readPhoto(context)
    }

    fun setDim(context: Context, value: Float) {
        dim = value.coerceIn(0f, MAX_DIM)
        prefs(context).edit().putFloat(KEY_DIM, dim).apply()
    }

    fun setZoom(context: Context, value: Float) {
        zoom = value.coerceIn(0f, 1f)
        prefs(context).edit().putFloat(KEY_ZOOM, zoom).apply()
    }

    fun setHideLogo(context: Context, value: Boolean) {
        hideLogo = value
        prefs(context).edit().putBoolean(KEY_HIDE_LOGO, value).apply()
    }

    fun setPrivateInToolbar(context: Context, value: Boolean) {
        privateInToolbar = value
        prefs(context).edit().putBoolean(KEY_PRIVATE_IN_TOOLBAR, value).apply()
    }

    /** Whether the homepage hides the Firefox logo and wordmark. */
    @JvmStatic
    fun logoHidden(context: Context): Boolean {
        ensureLoaded(context)
        return hideLogo
    }

    /** Whether the homepage hides its private browsing button, because the top bar shows it. */
    @JvmStatic
    fun privateButtonInToolbar(context: Context): Boolean {
        ensureLoaded(context)
        return privateInToolbar
    }

    /** Copies the picked picture into KiwiFox's files at screen size; returns false when it cannot be read. */
    suspend fun importPhoto(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val metrics = context.resources.displayMetrics
        val longSide = max(metrics.widthPixels, metrics.heightPixels)
        val bitmap = runCatching { decode(context, uri, longSide) }.getOrNull() ?: return@withContext false
        val file = File(context.filesDir, PHOTO_FILE).apply { parentFile?.mkdirs() }
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }
        file.outputStream().use { bitmap.compress(format, WEBP_QUALITY, it) }
        withContext(Dispatchers.Main) {
            photo = bitmap.asImageBitmap()
            setMode(context, Mode.PHOTO)
        }
        true
    }

    fun removePhoto(context: Context) {
        File(context.filesDir, PHOTO_FILE).delete()
        photo = null
        if (mode == Mode.PHOTO) setMode(context, Mode.THEME)
    }

    private fun readPhoto(context: Context): ImageBitmap? {
        val file = File(context.filesDir, PHOTO_FILE)
        if (!file.exists()) return null
        return runCatching { BitmapFactory.decodeFile(file.path)?.asImageBitmap() }.getOrNull()
    }

    /** Decodes [uri] with its EXIF rotation applied, its long side at most about [longSide] px. */
    private fun decode(context: Context, uri: Uri, longSide: Int): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val long = max(info.size.width, info.size.height)
                if (long > longSide) {
                    val scale = longSide.toFloat() / long
                    decoder.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
                }
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= longSide) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    internal fun bindPreference(fragment: PreferenceFragmentCompat) {
        val preference = fragment.findPreference<Preference>(SETTINGS_KEY) ?: return
        preference.setOnPreferenceClickListener {
            fragment.findNavController().navigate(R.id.kiwiWallpaperFragment)
            true
        }
    }

    @Composable
    internal fun WallpaperScreen(context: Context) {
        ensureLoaded(context)
        val scope = rememberCoroutineScope()
        var failed by remember { mutableStateOf(false) }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) scope.launch { failed = !importPhoto(context, uri) }
        }
        fun pick() = picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
        ) {
            Heading("Wallpaper")
            Mode.entries.forEach { option ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (option == Mode.PHOTO && photo == null) pick() else setMode(context, option)
                        }
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(option.label, style = MaterialTheme.typography.bodyLarge)
                        Text(option.summary, style = MaterialTheme.typography.bodySmall)
                    }
                    RadioButton(selected = (mode ?: Mode.THEME) == option, onClick = null)
                }
            }

            if (failed) {
                Text(
                    "That picture could not be read. Choose a JPEG, PNG, WebP or HEIC picture.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            Heading("Homepage")
            SwitchRow(
                "Hide the Firefox logo",
                "Leaves more of the wallpaper in view",
                hideLogo,
            ) { setHideLogo(context, it) }
            SwitchRow(
                "Private browsing button in the top bar",
                "Moves the mask button from the homepage to the address bar",
                privateInToolbar,
            ) { setPrivateInToolbar(context, it) }

            Heading("Live wallpaper")
            LivePicker(context)

            Heading("Photo")
            val current = photo
            if (current != null) {
                Box(
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .fillMaxWidth()
                        .height(180.dp)
                        .clipToBounds(),
                ) {
                    Image(
                        bitmap = current,
                        contentDescription = "The homepage photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface.copy(alpha = dim)))
                    Text(
                        "Homepage text",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
                Text(
                    "Dim: ${(dim * 100).toInt()}%. More dim keeps the homepage text easy to read.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
                )
                Slider(
                    value = dim,
                    onValueChange = { setDim(context, it) },
                    valueRange = 0f..MAX_DIM,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            } else {
                Text(
                    "No photo yet.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            Row(
                modifier = Modifier.padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = ::pick) { Text(if (current == null) "Choose a photo" else "Change photo") }
                if (current != null) {
                    OutlinedButton(onClick = { removePhoto(context) }) { Text("Remove photo") }
                }
            }
            Text(
                "Your photo or a live wallpaper replaces Firefox's own wallpaper; the dim applies to both. With " +
                    "the other choices, a wallpaper chosen in " +
                    "Firefox's Wallpapers setting draws on top. Private tabs keep their plain look.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
    }

    /** The live wallpapers, each animated in a small tile; a tap picks it. */
    @Composable
    private fun LivePicker(context: Context) {
        val selected = if (mode == Mode.LIVE) live else null
        KiwiLiveWallpaper.entries.chunked(2).forEach { row ->
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                row.forEach { wallpaper ->
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .border(
                                if (wallpaper == selected) 3.dp else 1.dp,
                                if (wallpaper == selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                RoundedCornerShape(12.dp),
                            )
                            .clickable { setLive(context, wallpaper) },
                    ) {
                        Box(modifier = Modifier.fillMaxWidth().height(150.dp).clipToBounds()) {
                            LiveWallpaperCanvas(wallpaper, Modifier.fillMaxSize())
                            Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface.copy(alpha = dim)))
                        }
                        Text(
                            wallpaper.label,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(start = 10.dp, top = 6.dp, end = 10.dp),
                        )
                        Text(
                            wallpaper.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 8.dp),
                        )
                    }
                }
                if (row.size == 1) Box(modifier = Modifier.weight(1f))
            }
        }
        if (mode == Mode.LIVE) {
            Text(
                "Dim: ${(dim * 100).toInt()}%. More dim keeps the homepage text easy to read.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
            )
            Slider(
                value = dim,
                onValueChange = { setDim(context, it) },
                valueRange = 0f..MAX_DIM,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Text(
                "Size: ${(zoom * 100).toInt()}%. 0% shows the whole animation; 100% fills the screen and crops the sides.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
            )
            Slider(
                value = zoom,
                onValueChange = { setZoom(context, it) },
                valueRange = 0f..1f,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }

    @Composable
    private fun SwitchRow(title: String, summary: String, checked: Boolean, onChange: (Boolean) -> Unit) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onChange(!checked) }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(summary, style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = checked, onCheckedChange = null)
        }
    }

    @Composable
    private fun Heading(text: String) {
        Text(
            text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
        )
    }
}

/** Settings > Customize > Homepage wallpaper. */
class KiwiWallpaperFragment : Fragment(), SystemInsetsPaddedFragment {
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { FirefoxTheme { KiwiWallpaper.WallpaperScreen(requireContext().applicationContext) } }
        }

    override fun onResume() {
        super.onResume()
        showToolbar(KiwiWallpaper.SCREEN_TITLE)
    }
}
