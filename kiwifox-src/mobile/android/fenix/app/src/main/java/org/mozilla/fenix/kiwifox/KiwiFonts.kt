/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.kiwifox

import android.content.Context
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * KiwiFox's coding fonts: four in the app (assets/kiwifox/fonts) and more that are downloaded the first
 * time a theme or the font picker asks for one, from Google Fonts' own repository (all under the SIL
 * Open Font License 1.1, whose text sits next to each font there). Downloaded files go to the same
 * folder as imported fonts, so they work offline after the first use.
 *
 * Each VS Code theme gets one of them ([forCodeTheme]) unless the user picked a font.
 */
internal object KiwiFonts {
    class Font(val file: String, val label: String, val url: String?)

    private const val GOOGLE = "https://raw.githubusercontent.com/google/fonts/main/ofl/"
    private const val TIMEOUT_MS = 20_000

    val FONTS = listOf(
        Font("JetBrainsMono.ttf", "JetBrains Mono", null),
        Font("FiraCode.ttf", "Fira Code", null),
        Font("CascadiaCode.ttf", "Cascadia Code", null),
        Font("SourceCodePro.ttf", "Source Code Pro", null),
        Font("VictorMono.ttf", "Victor Mono", GOOGLE + "victormono/VictorMono%5Bwght%5D.ttf"),
        Font("GeistMono.ttf", "Geist Mono", GOOGLE + "geistmono/GeistMono%5Bwght%5D.ttf"),
        Font("IBMPlexMono.ttf", "IBM Plex Mono", GOOGLE + "ibmplexmono/IBMPlexMono-Regular.ttf"),
        Font("Inconsolata.ttf", "Inconsolata", GOOGLE + "inconsolata/Inconsolata%5Bwdth,wght%5D.ttf"),
        Font("MartianMono.ttf", "Martian Mono", GOOGLE + "martianmono/MartianMono%5Bwdth,wght%5D.ttf"),
        Font("RedHatMono.ttf", "Red Hat Mono", GOOGLE + "redhatmono/RedHatMono%5Bwght%5D.ttf"),
        Font("SometypeMono.ttf", "Sometype Mono", GOOGLE + "sometypemono/SometypeMono%5Bwght%5D.ttf"),
        Font("SpaceMono.ttf", "Space Mono", GOOGLE + "spacemono/SpaceMono-Regular.ttf"),
    )

    /** The font each catalogue VS Code theme gets, by theme name; others get [DEFAULT_CODE_FONT]. */
    private val CODE_THEME_FONTS = mapOf(
        "tokyo night" to "JetBrainsMono.ttf",
        "gruvbox" to "IBMPlexMono.ttf",
        "gruvbox material" to "FiraCode.ttf",
        "nord" to "RedHatMono.ttf",
        "night owl" to "VictorMono.ttf",
        "dracula" to "FiraCode.ttf",
        "one dark pro" to "SourceCodePro.ttf",
        "monokai" to "SourceCodePro.ttf",
        "monokai pro" to "MartianMono.ttf",
        "ayu" to "SometypeMono.ttf",
        "ayu mirage" to "SometypeMono.ttf",
        "github" to "GeistMono.ttf",
        "github colorblind" to "GeistMono.ttf",
        "solarized" to "Inconsolata.ttf",
        "synthwave '84" to "SpaceMono.ttf",
        "cobalt2" to "VictorMono.ttf",
        "rosé pine" to "Inconsolata.ttf",
        "kanagawa" to "MartianMono.ttf",
        "everforest" to "RedHatMono.ttf",
        "shades of purple" to "CascadiaCode.ttf",
    )
    const val DEFAULT_CODE_FONT = "JetBrainsMono.ttf"

    /** The coding font for a VS Code theme named [name]. */
    fun forCodeTheme(name: String): String = CODE_THEME_FONTS[name.trim().lowercase()] ?: DEFAULT_CODE_FONT

    /** A readable name for a font file: the list's label, else the file name without its extension. */
    fun label(file: String): String = FONTS.firstOrNull { it.file == file }?.label ?: file.substringBeforeLast('.')

    fun isDownloadable(file: String): Boolean = FONTS.any { it.file == file && it.url != null }

    private val running = HashSet<String>()

    /**
     * Downloads [file] into [dir] in the background if it is one of [FONTS] and not there yet; calls
     * [onReady] on the main thread once it is saved and loads. A failed download is tried again next time.
     */
    fun download(context: Context, file: String, dir: File, onReady: () -> Unit) {
        val url = FONTS.firstOrNull { it.file == file }?.url ?: return
        val target = File(dir, file)
        if (target.isFile) return
        synchronized(running) { if (!running.add(file)) return }
        Thread({
            try {
                val connection = URL(url).openConnection() as HttpURLConnection
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                val bytes = connection.inputStream.use { it.readBytes() }
                connection.disconnect()
                dir.mkdirs()
                val part = File(dir, "$file.part")
                part.writeBytes(bytes)
                // Only a file Android can load becomes the font.
                Typeface.createFromFile(part)
                if (part.renameTo(target)) Handler(Looper.getMainLooper()).post(onReady) else part.delete()
            } catch (e: java.io.IOException) {
                File(dir, "$file.part").delete()
            } catch (e: RuntimeException) {
                File(dir, "$file.part").delete()
            } finally {
                synchronized(running) { running.remove(file) }
            }
        }, "KiwiFox font download").start()
    }
}
