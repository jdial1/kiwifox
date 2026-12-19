/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.kiwifox

import android.net.Uri
import mozilla.components.concept.fetch.Client
import mozilla.components.concept.fetch.Header
import mozilla.components.concept.fetch.MutableHeaders
import mozilla.components.concept.fetch.Request
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/**
 * Turns a link or a file into a [KiwiTheme].
 *
 * Links understood:
 * - addons.mozilla.org theme pages (resolved through the AMO API to the `.xpi`)
 * - direct `.xpi` / `.zip` / `manifest.json` / `.css` URLs
 * - reddit.com links are refused: Reddit's bot check blocks app traffic, so the popular
 *   r/FirefoxCSS themes are listed in [ThemeCatalog] with their GitHub links instead
 * - github.com repositories or files: every `.css` file is read and run through [CssThemeExtractor];
 *   a `manifest.json` with a `theme` key is preferred when the repository ships one
 * - color.firefox.com share links are refused with instructions (the payload is LZMA-compressed;
 *   export the theme from Firefox Color and import the file instead)
 * - VS Code color themes ([VsCodeTheme]): open-vsx.org and marketplace.visualstudio.com extension pages
 *   (the `.vsix` is downloaded from Open VSX), `.vsix` files, `*-color-theme.json` files, and GitHub
 *   repositories of VS Code extensions. A fragment `#light=<label>&dark=<label>` picks the themes.
 */
class ThemeImporter(private val client: Client) {
    class Imported(val theme: KiwiTheme, val notes: List<String>)

    private val userAgent = "KiwiFox/1.0 (Firefox for Android theme importer)"

    @Throws(ThemeImportException::class)
    fun importUrl(input: String): Imported {
        val imported = importUrlInternal(input, 0)
        return Imported(imported.theme.copy(source = input.trim()), imported.notes)
    }

    private fun importUrlInternal(input: String, depth: Int): Imported {
        val url = input.trim()
        if (depth > MAX_REDIRECT_DEPTH) throw ThemeImportException("too many link hops")
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: throw ThemeImportException("not a URL: $url")
        val host = uri.host?.lowercase() ?: throw ThemeImportException("not a URL: $url")
        val path = uri.path ?: ""
        return when {
            host.endsWith("addons.mozilla.org") -> importAmo(path)
            host == "color.firefox.com" -> throw ThemeImportException(
                "Firefox Color share links are compressed in a format this app cannot read. In Firefox Color, " +
                    "use Export and import the downloaded file here.",
            )
            host.endsWith("reddit.com") || host == "redd.it" -> throw ThemeImportException(
                "Reddit links cannot be fetched from the app. Pick the theme from the r/FirefoxCSS list, " +
                    "or paste the theme's GitHub link from the post.",
            )
            host == "open-vsx.org" -> importOpenVsx(path, VsCodeTheme.Selection.parse(uri.fragment))
            host == "marketplace.visualstudio.com" -> {
                val item = uri.getQueryParameter("itemName")?.takeIf { '.' in it }
                    ?: throw ThemeImportException("not an extension page: $url (expected ?itemName=publisher.name)")
                importOpenVsx("/extension/${item.substringBefore('.')}/${item.substringAfter('.')}", VsCodeTheme.Selection.parse(uri.fragment))
            }
            host == "github.com" -> importGithub(path, depth, VsCodeTheme.Selection.parse(uri.fragment))
            host == "raw.githubusercontent.com" || path.endsWith(".css") -> fromCss(fetchText(url), nameFromUrl(url))
            path.endsWith(".xpi") || path.endsWith(".zip") || path.endsWith(".vsix") -> fromZip(fetchBytes(url), nameFromUrl(url))
            path.endsWith(".json") -> fromManifestText(fetchText(url), nameFromUrl(url))
            else -> fromBytes(fetchBytes(url), nameFromUrl(url))
        }
    }

    /**
     * Imports a file picked by the user: `.xpi`, `.zip`, `manifest.json`, a KiwiFox theme JSON, `.css`, or a
     * VS Code `.vsix` or color theme JSON.
     */
    @Throws(ThemeImportException::class)
    fun importFile(bytes: ByteArray, displayName: String): Imported {
        val imported = fromBytes(bytes, displayName.substringBeforeLast('.'))
        return Imported(imported.theme.copy(source = displayName), imported.notes)
    }

    // ---- sources -------------------------------------------------------------------------------

    private fun importAmo(path: String): Imported {
        val slug = Regex("/addon/([^/]+)/?").find(path)?.groupValues?.get(1)
            ?: throw ThemeImportException("not an add-on page: addons.mozilla.org$path")
        val api = JSONObject(fetchText("https://services.addons.mozilla.org/api/v5/addons/addon/$slug/?lang=en-US"))
        val type = api.optString("type")
        if (type != "statictheme") throw ThemeImportException("'$slug' is a $type add-on, not a theme")
        val file = api.optJSONObject("current_version")?.optJSONObject("file")
            ?: throw ThemeImportException("AMO lists no downloadable file for '$slug'")
        val names = api.optJSONObject("name")
        var name = names?.optString("en-US").orEmpty()
        if (name.isBlank() && names != null) {
            val firstKey = names.keys().asSequence().firstOrNull()
            name = if (firstKey != null) names.optString(firstKey) else ""
        }
        return fromZip(fetchBytes(file.getString("url")), name.ifBlank { slug })
    }

    /** An Open VSX extension (`/extension/<publisher>/<name>`): its latest `.vsix`. */
    private fun importOpenVsx(path: String, selection: VsCodeTheme.Selection): Imported {
        val (vsix, name) = openVsxPackage(path)
        return fromVsix(vsix, name, selection)
    }

    /** Downloads an Open VSX extension's `.vsix`; returns it and the extension's display name. */
    private fun openVsxPackage(path: String): Pair<ByteArray, String> {
        val parts = path.trim('/').split('/').filter { it.isNotEmpty() }
        val at = parts.indexOfFirst { it == "extension" || it == "api" }
        val publisher = parts.getOrNull(at + 1)
        val ext = parts.getOrNull(at + 2)
        if (at < 0 || publisher == null || ext == null) throw ThemeImportException("not an Open VSX extension page: open-vsx.org$path")
        val api = runCatching { JSONObject(fetchText("https://open-vsx.org/api/$publisher/$ext", accept = "application/json")) }
            .getOrElse { if (it is ThemeImportException) throw it else throw ThemeImportException("Open VSX returned no data for $publisher.$ext") }
        if (api.has("error")) throw ThemeImportException("Open VSX: ${api.optString("error")}")
        val download = api.optJSONObject("files")?.optString("download")?.takeIf { it.isNotBlank() }
            ?: throw ThemeImportException("Open VSX lists no download for $publisher.$ext")
        return fetchBytes(download) to api.optString("displayName").ifBlank { ext }
    }

    @Suppress("ReturnCount")
    private fun importGithub(path: String, depth: Int, selection: VsCodeTheme.Selection = VsCodeTheme.Selection()): Imported {
        val parts = path.trim('/').split('/')
        if (parts.size < 2) throw ThemeImportException("GitHub link must point at a repository")
        val owner = parts[0]
        val repo = parts[1].removeSuffix(".git")
        var ref = "HEAD"
        var subPath = ""
        if (parts.size >= 4 && (parts[2] == "tree" || parts[2] == "blob")) {
            ref = parts[3]
            subPath = parts.drop(4).joinToString("/")
        }
        if (parts.getOrNull(2) == "blob" && subPath.isNotEmpty() && !subPath.endsWith("/")) {
            // A single file: css, manifest or theme json.
            val raw = "https://raw.githubusercontent.com/$owner/$repo/$ref/$subPath"
            return when {
                subPath.endsWith(".css") -> fromCss(fetchText(raw), repo)
                subPath.endsWith(".json") -> fromManifestText(fetchText(raw), repo)
                subPath.endsWith(".zip") || subPath.endsWith(".xpi") -> fromZip(fetchBytes(raw), repo)
                else -> throw ThemeImportException("unsupported file type: $subPath")
            }
        }
        val tree = JSONObject(fetchText("https://api.github.com/repos/$owner/$repo/git/trees/$ref?recursive=1", accept = "application/vnd.github+json"))
        val entries = tree.optJSONArray("tree") ?: throw ThemeImportException("GitHub returned no file list for $owner/$repo")
        val files = ArrayList<String>()
        for (i in 0 until entries.length()) {
            val e = entries.getJSONObject(i)
            if (e.optString("type") != "blob") continue
            val p = e.optString("path")
            if (subPath.isNotEmpty() && !p.startsWith("$subPath/")) continue
            files.add(p)
        }
        val resolvedRef = tree.optString("sha").ifBlank { ref }
        fun raw(p: String) = "https://raw.githubusercontent.com/$owner/$repo/$resolvedRef/$p"

        // A VS Code extension: its package.json lists the color theme files.
        val pkgPath = if (subPath.isEmpty()) "package.json" else "$subPath/package.json"
        if (pkgPath in files) {
            val pkg = runCatching { VsCodeTheme.parseJsonc(fetchText(raw(pkgPath))) }.getOrNull()
            if (pkg != null && VsCodeTheme.isExtensionPackage(pkg)) {
                val base = pkgPath.substringBeforeLast('/', "")
                val read = { p: String ->
                    val full = VsCodeTheme.normalize(if (base.isEmpty()) p else "$base/$p")
                    if (full in files) runCatching { fetchText(raw(full)) }.getOrNull() else null
                }
                val variants = VsCodeTheme.variants(pkg, read)
                if (variants.isEmpty()) {
                    throw ThemeImportException(
                        "$owner/$repo is a VS Code extension, but its theme files are made when it is built and " +
                            "are not in the repository. Use its open-vsx.org or VS Code Marketplace link instead.",
                    )
                }
                return fromVsCodeVariants(variants, VsCodeTheme.displayName(pkg, read).ifBlank { repo }, selection)
            }
        }

        // A repository that ships a static theme manifest is a desktop theme: use that directly.
        files.firstOrNull { it.endsWith("manifest.json") && it.count { c -> c == '/' } <= 1 }?.let { manifestPath ->
            val manifest = runCatching { JSONObject(fetchText(raw(manifestPath))) }.getOrNull()
            if (manifest != null && manifest.has("theme")) {
                // Header images are referenced relative to the manifest; fetch just those.
                val dir = manifestPath.substringBeforeLast('/', "")
                val images = HashMap<String, ByteArray>()
                for (path in referencedImages(manifest)) {
                    val full = if (dir.isEmpty()) path else "$dir/$path"
                    if (full in files) runCatching { fetchBytes(raw(full)) }.getOrNull()?.let { images[path] = it }
                }
                return fromManifest(manifest, repo, images)
            }
        }

        val cssFiles = files.filter { it.endsWith(".css") }
        if (cssFiles.isEmpty()) throw ThemeImportException("$owner/$repo contains no .css files or theme manifest")
        val (css, source) = repoCss(cssFiles) { p -> fetchText(raw(p)) }
        // user.js carries the prefs that change layout on desktop (density, devPixelsPerPx).
        val userJsPath = files.filter { it.endsWith("user.js") }.minByOrNull { it.count { c -> c == '/' } }
        val userJs = userJsPath?.let { runCatching { fetchText(raw(it)) }.getOrNull() }
        val imported = fromCss(css, repo, userJs) { p -> if (p in files) fetchBytes(raw(p)) else null }
        val read = "read $source" + (if (userJs != null) " and $userJsPath" else "") + " from $owner/$repo"
        return Imported(imported.theme, listOf(read) + imported.notes)
    }

    // ---- formats -------------------------------------------------------------------------------

    private fun fromBytes(bytes: ByteArray, name: String): Imported {
        if (bytes.size >= 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) return fromZip(bytes, name)
        val text = String(bytes, Charsets.UTF_8)
        val trimmed = text.removePrefix("\uFEFF").trimStart()
        // VS Code theme files may start with a comment.
        val jsonc = trimmed.startsWith("/") && VsCodeTheme.stripJsonc(trimmed).trimStart().startsWith("{")
        return when {
            trimmed.startsWith("{") || jsonc -> fromManifestText(text, name)
            trimmed.contains(":root") || trimmed.contains("--") -> fromCss(text, name)
            else -> throw ThemeImportException("unrecognized file: expected a .xpi/.zip theme, a manifest.json, a KiwiFox theme JSON, a userChrome.css, or a VS Code .vsix or color theme JSON")
        }
    }

    private fun fromZip(bytes: ByteArray, name: String): Imported {
        if (zipHas(bytes, VSIX_PACKAGE)) return fromVsix(bytes, name, VsCodeTheme.Selection())
        // A zipped `chrome` folder (how many r/FirefoxCSS themes are released) is read like a repository.
        val cssFiles = LinkedHashMap<String, String>()
        val others = LinkedHashMap<String, ByteArray>()
        var manifestText: String? = null
        var userJs: String? = null
        var total = 0
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                val data = zip.readBytes()
                total += data.size
                if (total > MAX_DOWNLOAD_BYTES) throw ThemeImportException("archive larger than ${MAX_DOWNLOAD_BYTES / (1024 * 1024)} MB unpacked; not a theme")
                when {
                    entry.name == "manifest.json" || entry.name.endsWith("/manifest.json") ->
                        if (manifestText == null) manifestText = data.toString(Charsets.UTF_8)
                    entry.name.endsWith(".css") -> cssFiles[entry.name] = data.toString(Charsets.UTF_8)
                    entry.name.endsWith("user.js") && userJs == null -> userJs = data.toString(Charsets.UTF_8)
                    else -> others[entry.name] = data
                }
            }
        }
        // A static theme package: the manifest plus its header images.
        manifestText?.let { return fromManifestText(it, name, others) }
        if (cssFiles.isNotEmpty()) return fromCss(repoCss(cssFiles.keys) { cssFiles[it] }.first, name, userJs) { others[it] }
        throw ThemeImportException("archive has no manifest.json or .css files; this is not a Firefox theme package")
    }


    private fun fromManifestText(text: String, name: String, files: Map<String, ByteArray> = emptyMap()): Imported {
        // VS Code theme files may have comments and trailing commas.
        val json = runCatching { JSONObject(text.removePrefix("\uFEFF")) }.getOrNull()
            ?: runCatching { VsCodeTheme.parseJsonc(text) }.getOrElse { throw ThemeImportException("not valid JSON") }
        if (VsCodeTheme.isColorTheme(json)) {
            val imported = fromManifest(VsCodeTheme.toManifest(json, name), name, files, VS_CODE_NOTE)
            val syntax = VsCodeTheme.syntaxColors(json)
            return Imported(imported.theme.copy(syntax = mapOf("light" to syntax, "dark" to syntax)), imported.notes)
        }
        if (VsCodeTheme.isExtensionPackage(json)) {
            throw ThemeImportException(
                "this is a VS Code extension's package.json. Import the extension's .vsix file, one of its " +
                    "color theme .json files, or its open-vsx.org link instead.",
            )
        }
        // A KiwiFox theme file exported by this app or by the desktop pipeline.
        if (!json.has("theme") && json.has("light") && json.has("dark")) {
            val theme = KiwiTheme.fromJson(id = "", text = text, builtIn = false, fallbackName = name)
            if (theme.light.isEmpty()) throw ThemeImportException("KiwiFox theme file has no light colors")
            return Imported(theme, emptyList())
        }
        return fromManifest(json, name, files)
    }

    private fun fromManifest(
        manifest: JSONObject,
        name: String,
        files: Map<String, ByteArray> = emptyMap(),
        note: String? = null,
    ): Imported {
        val converted = ThemeConverter.convert(manifest, name, files)
        // A VS Code theme sets keys desktop has no default for; the converter's "dropped" note is not useful.
        val notes = if (note != null) listOf(note) else converted.notes
        return Imported(converted.theme, notes)
    }

    /** A VS Code extension package: its light and dark color themes. */
    private fun fromVsix(bytes: ByteArray, name: String, selection: VsCodeTheme.Selection): Imported {
        val (pkg, read) = vsixReader(bytes)
        val variants = VsCodeTheme.variants(pkg, read)
        if (variants.isEmpty()) throw ThemeImportException("this VS Code extension has no color themes")
        return fromVsCodeVariants(variants, VsCodeTheme.displayName(pkg, read).ifBlank { name }, selection)
    }

    private fun fromVsCodeVariants(variants: List<VsCodeTheme.Variant>, name: String, selection: VsCodeTheme.Selection): Imported {
        var (light, dark) = VsCodeTheme.pick(variants, selection)
        // `ext:<publisher>.<name>[/<label>]`: the theme comes from another extension on Open VSX.
        fun other(value: String?, wantDark: Boolean): VsCodeTheme.Variant? {
            if (value == null || !value.startsWith("ext:")) return null
            val spec = value.removePrefix("ext:")
            val id = spec.substringBefore('/')
            if ('.' !in id) throw ThemeImportException("'$value': expected ext:<publisher>.<name>")
            val (bytes, _) = openVsxPackage("/extension/${id.substringBefore('.')}/${id.substringAfter('.')}")
            val (pkg, read) = vsixReader(bytes)
            val all = VsCodeTheme.variants(pkg, read)
            val label = spec.substringAfter('/', "").ifBlank { null }
            val sel = if (wantDark) VsCodeTheme.Selection(dark = label) else VsCodeTheme.Selection(light = label)
            val (l, d) = VsCodeTheme.pick(all, sel)
            return (if (wantDark) d else l) ?: all.firstOrNull()
        }
        other(selection.light, wantDark = false)?.let { light = it }
        other(selection.dark, wantDark = true)?.let { dark = it }
        val manifest = VsCodeTheme.toManifest(name, light?.json, dark?.json)
        val used = listOfNotNull(light?.let { "light: ${it.label}" }, dark?.let { "dark: ${it.label}" }).joinToString(", ")
        val single = if (light == null || dark == null) " (the same in both modes)" else ""
        val imported = fromManifest(manifest, name, note = "VS Code theme, $used$single")
        val lightSyntax = (light ?: dark)?.let { VsCodeTheme.syntaxColors(it.json) }
        val darkSyntax = (dark ?: light)?.let { VsCodeTheme.syntaxColors(it.json) }
        val syntax = listOfNotNull(lightSyntax?.let { "light" to it }, darkSyntax?.let { "dark" to it }).toMap()
        return Imported(imported.theme.copy(syntax = syntax), imported.notes)
    }

    /** A `.vsix`'s `extension/package.json` and a reader for its other JSON files (paths relative to it). */
    private fun vsixReader(bytes: ByteArray): Pair<JSONObject, (String) -> String?> {
        val texts = HashMap<String, String>()
        var total = 0
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory || !entry.name.startsWith("extension/") || !entry.name.endsWith(".json")) continue
                val data = zip.readBytes()
                total += data.size
                if (total > MAX_DOWNLOAD_BYTES) throw ThemeImportException("extension's JSON files are larger than ${MAX_DOWNLOAD_BYTES / (1024 * 1024)} MB; not a theme")
                texts[entry.name.removePrefix("extension/")] = data.toString(Charsets.UTF_8)
            }
        }
        val pkg = texts["package.json"]?.let { VsCodeTheme.parseJsonc(it) }
            ?: throw ThemeImportException("the .vsix has no extension/package.json")
        return pkg to { p: String -> texts[VsCodeTheme.normalize(p)] }
    }

    private fun zipHas(bytes: ByteArray, name: String): Boolean = runCatching {
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            generateSequence { zip.nextEntry }.any { it.name == name }
        }
    }.getOrDefault(false)

    /** Image paths a static theme manifest references (`theme_frame`, `additional_backgrounds`). */
    private fun referencedImages(manifest: JSONObject): List<String> {
        val out = ArrayList<String>()
        for (block in listOf(manifest.optJSONObject("theme"), manifest.optJSONObject("dark_theme"))) {
            val images = block?.optJSONObject("images") ?: continue
            images.optString("theme_frame").takeIf { it.isNotBlank() }?.let(out::add)
            val extra = images.optJSONArray("additional_backgrounds") ?: continue
            for (i in 0 until extra.length()) (extra.opt(i) as? String)?.let(out::add)
        }
        return out.map { it.removePrefix("./").removePrefix("/") }.distinct()
    }

    /** @param readFile returns a theme file's bytes by repository path (for icons), or null. */
    private fun fromCss(
        css: String,
        name: String,
        userJs: String? = null,
        readFile: (String) -> ByteArray? = { null },
    ): Imported {
        val (manifest, notes) = CssThemeExtractor.toManifest(css, name)
        val converted = ThemeConverter.convert(manifest, name)
        // Colors come from the manifest; radius, font, sizes and scale from the CSS rules and user.js.
        val layout = CssStyleExtractor.extract(css, userJs)
        val style = converted.theme.style.overlay(layout.style)
        val layoutNotes = if (layout.style.isEmpty) listOf("no layout settings that apply on Android") else layout.notes
        val icons = themeIcons(css, readFile)
        val theme = converted.theme.copy(
            style = style,
            icons = icons.names,
            pendingFiles = converted.theme.pendingFiles + icons.files,
        )
        return Imported(theme, notes + converted.notes + layoutNotes + listOfNotNull(icons.note))
    }

    private class Icons(val names: Map<String, String>, val files: Map<String, ByteArray>, val note: String?)

    /** The toolbar icons the CSS sets ([CssIconExtractor]), read and checked; files named `icon-<key>.<ext>`. */
    private fun themeIcons(css: String, readFile: (String) -> ByteArray?): Icons {
        val urls = CssIconExtractor.extract(css)
        if (urls.isEmpty()) return Icons(emptyMap(), emptyMap(), null)
        val names = LinkedHashMap<String, String>()
        val files = LinkedHashMap<String, ByteArray>()
        val missed = ArrayList<String>()
        for ((key, url) in urls) {
            val label = CssIconExtractor.LABELS[key] ?: key
            val bytes = runCatching { iconBytes(url, readFile) }.getOrNull()?.takeIf { it.size <= MAX_ICON_BYTES }
            val ext = bytes?.let(KiwiThemeIcons::kind)
            if (bytes == null || ext == null) {
                missed.add(label)
                continue
            }
            names[key] = "icon-$key.$ext"
            files["icon-$key.$ext"] = bytes
        }
        val note = buildString {
            if (names.isNotEmpty()) append("toolbar icons: ").append(names.keys.joinToString { CssIconExtractor.LABELS[it] ?: it })
            if (missed.isNotEmpty()) {
                if (isNotEmpty()) append("; ")
                append("icons not readable: ").append(missed.joinToString())
            }
        }
        return Icons(names, files, note)
    }

    private fun iconBytes(url: String, readFile: (String) -> ByteArray?): ByteArray? = when {
        url.startsWith("data:", ignoreCase = true) -> decodeDataUrl(url)
        url.startsWith("repo:") -> readFile(url.removePrefix("repo:"))
        url.startsWith("https://") -> fetchBytes(url)
        else -> null
    }

    private fun decodeDataUrl(url: String): ByteArray? {
        val comma = url.indexOf(',')
        if (comma < 0) return null
        val meta = url.substring(5, comma)
        val data = url.substring(comma + 1)
        return if (meta.endsWith(";base64", ignoreCase = true)) {
            android.util.Base64.decode(data, android.util.Base64.DEFAULT)
        } else {
            Uri.decode(data).toByteArray(Charsets.UTF_8)
        }
    }

    // ---- network -------------------------------------------------------------------------------

    private fun fetchText(url: String, accept: String = "*/*"): String = String(fetchBytes(url, accept), Charsets.UTF_8)

    private fun fetchBytes(url: String, accept: String = "*/*"): ByteArray {
        val request = Request(
            url = url,
            headers = MutableHeaders(listOf(Header("User-Agent", userAgent), Header("Accept", accept))),
            connectTimeout = Pair(15L, TimeUnit.SECONDS),
            readTimeout = Pair(30L, TimeUnit.SECONDS),
            cookiePolicy = Request.CookiePolicy.OMIT,
        )
        val response = try {
            client.fetch(request)
        } catch (e: IOException) {
            throw ThemeImportException("could not download $url (${e.message ?: "network error"})")
        }
        response.use {
            if (it.status !in 200..299) throw ThemeImportException("HTTP ${it.status} for $url")
            return it.body.useStream { stream -> readLimited(stream) }
        }
    }

    private fun readLimited(stream: java.io.InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = stream.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > MAX_DOWNLOAD_BYTES) throw ThemeImportException("download larger than ${MAX_DOWNLOAD_BYTES / (1024 * 1024)} MB; not a theme")
        }
        return out.toByteArray()
    }

    private fun nameFromUrl(url: String): String =
        url.substringBefore('?').trimEnd('/').substringAfterLast('/').substringBeforeLast('.').ifBlank { "imported theme" }

    companion object {
        /**
         * The CSS of a userChrome.css theme as desktop loads it: its userChrome.css with imports inlined
         * ([CssBundler]). Without a userChrome.css, every file is read (userChrome.css-less snippets).
         * Returns the CSS and a description of what was read.
         */
        internal fun repoCss(paths: Collection<String>, read: (String) -> String?): Pair<String, String> {
            val cache = HashMap<String, String?>()
            val cached = { p: String -> if (p in paths) cache.getOrPut(p) { runCatching { read(p) }.getOrNull() } else null }
            CssBundler.findEntry(paths)?.let { entry ->
                val css = CssBundler.bundle(entry, cached)
                if (css.isNotBlank()) return css to "$entry and the ${cache.size - 1} file(s) it imports"
            }
            val css = StringBuilder()
            for (p in paths.sorted().take(MAX_CSS_FILES)) {
                css.append("\n/* $p */\n").append(cached(p)?.let { CssBundler.rebase(it, p.substringBeforeLast('/', "")) } ?: "")
                if (css.length > MAX_CSS_BYTES) break
            }
            return css.toString() to "${minOf(paths.size, MAX_CSS_FILES)} css file(s)"
        }

        private const val VSIX_PACKAGE = "extension/package.json"
        private const val VS_CODE_NOTE = "VS Code theme"
        private const val MAX_REDIRECT_DEPTH = 3
        private const val MAX_CSS_FILES = 40
        private const val MAX_CSS_BYTES = 2 * 1024 * 1024
        private const val MAX_DOWNLOAD_BYTES = 8 * 1024 * 1024
        private const val MAX_ICON_BYTES = 512 * 1024
    }
}
