/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.kiwifox

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.withStyle
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.key
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import kotlin.math.exp
import kotlin.random.Random

/**
 * The "Code stream" live wallpaper: KiwiFox's own source code typed out line by line, like a terminal,
 * in the selected VS Code theme's syntax colors ([KiwiTheme.syntax]). Other themes use their own
 * Material colors. The code is assets/kiwifox/code/ (copied there by apply_kiwifox.py), from random files
 * and lines, with a joke file from assets/kiwifox/code-eggs/ now and then.
 */
internal object KiwiCodeStream {
    private const val ASSET_DIR = "kiwifox/code"

    /** Joke files ("Easter eggs"), typed whole now and then: kiwifox-src's assets/kiwifox/code-eggs/. */
    private const val EGG_DIR = "kiwifox/code-eggs"
    private const val EGG_CHANCE = 0.2
    private const val CHUNK_MIN = 40
    private const val CHUNK_MAX = 160

    /** The prompt line typed before each file, as `cat` in a terminal. It also resets the highlighter. */
    const val PROMPT = "$ cat "

    /**
     * Endless source lines: a random file from [ASSET_DIR], from a random line, for a random number of lines;
     * now and then a whole joke file from [EGG_DIR]. Each starts with a [PROMPT] line naming the file.
     */
    class Feed(private val context: Context, private val random: Random = Random.Default) {
        private val files = list(ASSET_DIR)
        private val eggs = list(EGG_DIR)
        private val queue = ArrayDeque<String>()
        private var last: String? = null

        fun next(): String {
            if (queue.isEmpty()) refill()
            return queue.removeFirst()
        }

        private fun refill() {
            val egg = eggs.isNotEmpty() && (files.isEmpty() || random.nextDouble() < EGG_CHANCE)
            val pool = (if (egg) eggs else files).ifEmpty { emptyList() }
            val name = pool.filter { it != last }.ifEmpty { pool }.randomOrNull(random)
            val lines = name?.let { read((if (egg) EGG_DIR else ASSET_DIR) + "/" + it, skipHeader = !egg) }.orEmpty()
            if (name == null || lines.isEmpty()) {
                queue.addAll(listOf("fun main() {", "    println(\"KiwiFox\")", "}", ""))
                return
            }
            last = name
            val start = if (egg || lines.size <= CHUNK_MIN) 0 else random.nextInt(lines.size - CHUNK_MIN)
            val count = if (egg) lines.size else random.nextInt(CHUNK_MIN, CHUNK_MAX)
            queue.add("")
            queue.add(PROMPT + name.removeSuffix(".txt"))
            queue.addAll(lines.subList(start, minOf(lines.size, start + count)))
        }

        private fun list(dir: String) = runCatching { context.assets.list(dir)?.toList() }.getOrNull().orEmpty()

        /** A file's lines, without imports and repeated blank lines, and without its license header if [skipHeader]. */
        private fun read(path: String, skipHeader: Boolean): List<String> {
            val text = runCatching { context.assets.open(path).bufferedReader().use { it.readText() } }.getOrNull() ?: return emptyList()
            val out = ArrayList<String>()
            var blank = false
            var header = skipHeader
            for (raw in text.replace("\r\n", "\n").split('\n')) {
                val line = raw.trimEnd().replace("\t", "    ")
                if (header) {
                    if (line.startsWith("/*") || line.startsWith(" *") || line.startsWith("*/") || line.isEmpty()) continue
                    header = false
                }
                if (line.startsWith("import ")) continue
                if (line.isEmpty()) {
                    if (blank) continue
                    blank = true
                } else {
                    blank = false
                }
                out.add(line)
            }
            return out
        }
    }

    /** Token kinds of one line, as (start, end, kind) spans. [inComment] carries a block comment over lines. */
    class Highlighter(private var inComment: Boolean = false) {
        /** A highlighter in the same state, for a line that is not finished yet. */
        fun fork() = Highlighter(inComment)

        fun spans(line: String): List<Triple<Int, Int, String>> {
            val out = ArrayList<Triple<Int, Int, String>>()
            if (line.startsWith(PROMPT)) {
                inComment = false
                return listOf(Triple(0, 1, "keyword"), Triple(2, line.length, "string"))
            }
            var i = 0
            while (i < line.length) {
                if (inComment) {
                    val end = line.indexOf("*/", i)
                    val stop = if (end < 0) line.length else end + 2
                    out.add(Triple(i, stop, "comment"))
                    if (end >= 0) inComment = false
                    i = stop
                    continue
                }
                val c = line[i]
                when {
                    line.startsWith("//", i) -> { out.add(Triple(i, line.length, "comment")); i = line.length }
                    line.startsWith("/*", i) -> { inComment = true }
                    c == '"' || c == '\'' -> {
                        var j = i + 1
                        while (j < line.length && line[j] != c) j += if (line[j] == '\\') 2 else 1
                        val stop = minOf(j + 1, line.length)
                        out.add(Triple(i, stop, "string"))
                        i = stop
                    }
                    c.isDigit() -> {
                        var j = i
                        while (j < line.length && (line[j].isLetterOrDigit() || line[j] == '.' || line[j] == '_')) j++
                        out.add(Triple(i, j, "number"))
                        i = j
                    }
                    c == '@' || c.isLetter() || c == '_' -> {
                        var j = i + 1
                        while (j < line.length && (line[j].isLetterOrDigit() || line[j] == '_')) j++
                        val word = line.substring(i, j)
                        val kind = when {
                            c == '@' -> "type"
                            word in KEYWORDS -> "keyword"
                            word[0].isUpperCase() -> "type"
                            line.getOrNull(j) == '(' -> "function"
                            else -> "variable"
                        }
                        out.add(Triple(i, j, kind))
                        i = j
                    }
                    c in OPERATORS -> {
                        var j = i
                        while (j < line.length && line[j] in OPERATORS) j++
                        out.add(Triple(i, j, "operator"))
                        i = j
                    }
                    else -> i++
                }
            }
            return out
        }
    }

    private val KEYWORDS = setOf(
        "fun", "val", "var", "if", "else", "when", "for", "while", "do", "return", "class", "object", "interface",
        "private", "internal", "public", "protected", "override", "open", "data", "enum", "companion", "const",
        "import", "package", "is", "in", "as", "null", "true", "false", "this", "super", "throw", "try", "catch",
        "finally", "break", "continue", "by", "get", "set", "lateinit", "inline", "suspend", "operator", "vararg",
        // C and friends, for the joke files.
        "float", "double", "long", "int", "short", "char", "void", "const", "static", "unsigned", "register",
        "switch", "case", "default", "struct", "goto", "def", "function", "let", "typeof",
    )
    private const val OPERATORS = "=+-*/<>!&|?:%^~"

    /** The colors to type with: the theme's VS Code syntax colors for this mode, else ones from [fallback]. */
    fun palette(theme: KiwiTheme?, dark: Boolean, fallback: androidx.compose.material3.ColorScheme): Map<String, Color> {
        val syntax = theme?.syntax?.get(if (dark) "dark" else "light") ?: theme?.syntax?.values?.firstOrNull()
        if (!syntax.isNullOrEmpty()) {
            val text = Color(syntax["text"] ?: fallback.onSurface.toArgb())
            return KiwiTheme.SYNTAX_TOKENS.associateWith { k -> syntax[k]?.let { Color(it) } ?: if (k == "background") fallback.background else text }
        }
        return mapOf(
            "background" to fallback.background, "text" to fallback.onSurface, "comment" to fallback.onSurfaceVariant,
            "keyword" to fallback.primary, "string" to fallback.tertiary, "number" to fallback.tertiary,
            "function" to fallback.secondary, "type" to fallback.primary, "variable" to fallback.onSurface,
            "operator" to fallback.onSurfaceVariant, "cursor" to fallback.primary,
        )
    }

    /** The theme's bold/italic flags by token kind for [dark] or light mode (VS Code themes; else none). */
    fun fontStyles(theme: KiwiTheme?, dark: Boolean): Map<String, Int> {
        val tokens = theme?.syntax?.get(if (dark) "dark" else "light") ?: return emptyMap()
        return tokens.filterKeys { it.endsWith(VsCodeTheme.STYLE_SUFFIX) }.mapKeys { it.key.removeSuffix(VsCodeTheme.STYLE_SUFFIX) }
    }

    fun styled(
        line: String,
        highlighter: Highlighter,
        colors: Map<String, Color>,
        styles: Map<String, Int> = emptyMap(),
    ): AnnotatedString = buildAnnotatedString {
        var at = 0
        for ((start, end, kind) in highlighter.spans(line)) {
            if (start > at) append(line.substring(at, start))
            val flags = styles[kind] ?: 0
            val span = SpanStyle(
                color = colors[kind] ?: colors.getValue("text"),
                fontWeight = if (flags and VsCodeTheme.STYLE_BOLD != 0) androidx.compose.ui.text.font.FontWeight.Bold else null,
                fontStyle = if (flags and VsCodeTheme.STYLE_ITALIC != 0) androidx.compose.ui.text.font.FontStyle.Italic else null,
            )
            withStyle(span) { append(line.substring(start, end)) }
            at = end
        }
        if (at < line.length) append(line.substring(at))
    }
}

/** A finished line, keyed so it is laid out once while it scrolls up. */
private class DoneLine(val id: Long, val text: AnnotatedString)

/** What [CodeStreamWallpaper] types; separate state, so typing redraws only the line being typed. */
private class StreamState(first: String) {
    val done = mutableStateListOf<DoneLine>()
    var current by mutableStateOf(first)
    var typed by mutableIntStateOf(0)
    var cursorOn by mutableStateOf(true)
    /** Pixels the text still has to move up: added when the text grows, eased to 0 every frame. */
    val lag = mutableFloatStateOf(0f)
    var nextId = 0L
}

/**
 * Types code from the bottom of the screen up, as a terminal does, and glides the text up as it grows.
 * Stands still when [animate] is false.
 */
@Composable
internal fun CodeStreamWallpaper(animate: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.5f
    val theme = KiwiThemeManager.current
    val colors = remember(theme, dark, scheme) { KiwiCodeStream.palette(theme, dark, scheme) }
    val styles = remember(theme, dark) { KiwiCodeStream.fontStyles(theme, dark) }
    // A coding font: the style's font when it is one of KiwiFox's coding fonts (a VS Code theme gets one,
    // see KiwiFonts), else JetBrains Mono. KiwiStyles.current changes once a downloaded font is ready.
    val fontFile = KiwiThemeManager.style.fontFile
    val ready = mozilla.components.compose.base.theme.KiwiStyles.current
    val codeFont = remember(fontFile, ready) {
        val name = fontFile?.takeIf { f -> KiwiFonts.FONTS.any { it.file == f } } ?: CODE_FONT
        KiwiThemeManager.typeface(context, name)?.let { FontFamily(it) } ?: FontFamily.Monospace
    }
    val feed = remember { KiwiCodeStream.Feed(context) }
    val highlighter = remember(colors) { KiwiCodeStream.Highlighter() }
    val state = remember(colors) { StreamState(feed.next()) }
    BoxWithConstraints(modifier = modifier.background(colors.getValue("background"))) {
        // The font size that fits COLUMNS monospace characters across the width (a character is 0.6 em wide).
        val density = LocalDensity.current
        val fontPx = with(density) { (maxWidth.toPx() - 16.dp.toPx()) / (COLUMNS * CHAR_WIDTH_EM) }
        val style = remember(fontPx, codeFont) {
            with(density) {
                TextStyle(fontFamily = codeFont, fontSize = fontPx.toSp(), lineHeight = (fontPx * LINE_HEIGHT_EM).toSp())
            }
        }
        val rows = (constraints.maxHeight / (fontPx * LINE_HEIGHT_EM)).toInt() + 1
        val keep = rows + 2
        LaunchedEffect(state, animate, keep) {
            fun finish(line: String) {
                state.done.add(DoneLine(state.nextId++, KiwiCodeStream.styled(line, highlighter, colors, styles)))
                // Trim old lines in batches, rarely: a trim shrinks the text, which must not move it.
                if (state.done.size > keep * 2) state.done.removeRange(0, state.done.size - keep)
            }
            if (!animate) {
                // A still screen of code.
                state.done.clear()
                repeat(keep) { finish(feed.next()) }
                state.current = feed.next()
                state.typed = 0
                return@LaunchedEffect
            }
            var last = withFrameMillis { it }
            var budget = 0.0
            var pauseUntil = 0L
            // Each line gets its own speed: 2x to 3x the base speed.
            fun speed() = CHARS_PER_MS * (MIN_SPEEDUP + Random.nextDouble() * (MAX_SPEEDUP - MIN_SPEEDUP))
            var lineSpeed = speed()
            var blinkAt = last
            while (true) {
                val now = withFrameMillis { it }
                val dt = (now - last).coerceIn(0L, MAX_FRAME_MS)
                last = now
                // Ease the text up: the lag shrinks by the same share every millisecond.
                val lag = state.lag.floatValue
                if (lag != 0f) state.lag.floatValue = if (lag < 0.5f) 0f else (lag * exp(-dt / SCROLL_EASE_MS)).toFloat()
                if (now - blinkAt > BLINK_MS) {
                    state.cursorOn = !state.cursorOn
                    blinkAt = now
                }
                if (now < pauseUntil) continue
                val line = state.current
                // Indentation appears at once; the rest is typed at a jittery pace.
                if (state.typed == 0) state.typed = line.length - line.trimStart().length
                budget += dt * lineSpeed * (0.6 + Random.nextDouble() * 0.8)
                val step = budget.toInt()
                if (step > 0) {
                    budget -= step
                    state.typed = minOf(line.length, state.typed + step)
                }
                if (state.typed >= line.length) {
                    finish(line)
                    state.current = feed.next()
                    state.typed = 0
                    budget = 0.0
                    pauseUntil = now + (if (line.isBlank()) BLANK_PAUSE_MS else LINE_PAUSE_MS) / 2
                    lineSpeed = speed()
                }
            }
        }
        // The newest line sits at the bottom; older lines grow upward past the top edge, which clips them.
        // A slight blur softens the code into a background (Android 12+; older versions skip it).
        Box(
            modifier = Modifier.fillMaxSize().clipToBounds().blur(GLASS_BLUR).padding(horizontal = 8.dp),
            contentAlignment = Alignment.BottomStart,
        ) {
            var height by remember(state) { mutableIntStateOf(-1) }
            Column(
                modifier = Modifier
                    .wrapContentHeight(align = Alignment.Bottom, unbounded = true)
                    .onSizeChanged { size ->
                        // Growth moves the text up at once; hold it down by that much and let it glide.
                        if (height >= 0 && size.height > height && animate) state.lag.floatValue += (size.height - height).toFloat()
                        height = size.height
                    }
                    .graphicsLayer { translationY = state.lag.floatValue },
            ) {
                DoneLines(state, style, colors.getValue("text"))
                if (animate) TypingLine(state, highlighter, colors, styles, style)
            }
        }
        // Frosted glass: the background color over the code, so it sits behind the page's own content.
        Box(modifier = Modifier.fillMaxSize().background(colors.getValue("background").copy(alpha = GLASS_ALPHA)))
    }
}

@Composable
private fun DoneLines(state: StreamState, style: TextStyle, color: Color) {
    for (line in state.done) {
        key(line.id) { Text(line.text, style = style, color = color) }
    }
}

@Composable
private fun TypingLine(
    state: StreamState,
    highlighter: KiwiCodeStream.Highlighter,
    colors: Map<String, Color>,
    styles: Map<String, Int>,
    style: TextStyle,
) {
    val partial = buildAnnotatedString {
        append(KiwiCodeStream.styled(state.current.take(state.typed), highlighter.fork(), colors, styles))
        withStyle(SpanStyle(color = if (state.cursorOn) colors.getValue("cursor") else Color.Transparent)) { append("\u2588") }
    }
    Text(partial, style = style, color = colors.getValue("text"))
}

private const val CHARS_PER_MS = 0.25
private const val CODE_FONT = "JetBrainsMono.ttf"
private const val MIN_SPEEDUP = 2.0
private const val MAX_SPEEDUP = 3.0
private const val LINE_PAUSE_MS = 25L
private const val BLANK_PAUSE_MS = 150L
private const val COLUMNS = 60
private const val CHAR_WIDTH_EM = 0.6f
private const val LINE_HEIGHT_EM = 1.3f
private const val BLINK_MS = 500L
private const val SCROLL_EASE_MS = 70.0
private const val GLASS_ALPHA = 0.3f
private val GLASS_BLUR = 0.8.dp
private const val MAX_FRAME_MS = 100L
