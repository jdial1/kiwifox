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

    fun styled(line: String, highlighter: Highlighter, colors: Map<String, Color>): AnnotatedString = buildAnnotatedString {
        var at = 0
        for ((start, end, kind) in highlighter.spans(line)) {
            if (start > at) append(line.substring(at, start))
            withStyle(SpanStyle(color = colors[kind] ?: colors.getValue("text"))) { append(line.substring(start, end)) }
            at = end
        }
        if (at < line.length) append(line.substring(at))
    }
}

/** Types code from the bottom of the screen up, as a terminal does. Stands still when [animate] is false. */
@Composable
internal fun CodeStreamWallpaper(animate: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.5f
    val colors = KiwiCodeStream.palette(KiwiThemeManager.current, dark, scheme)
    val feed = remember { KiwiCodeStream.Feed(context) }
    val highlighter = remember(colors) { KiwiCodeStream.Highlighter() }
    // Finished lines (styled once) and the line being typed.
    val done = remember(colors) { mutableStateListOf<AnnotatedString>() }
    var current by remember(colors) { mutableStateOf(feed.next()) }
    var typed by remember(colors) { mutableIntStateOf(0) }
    var cursorOn by remember { mutableStateOf(true) }
    BoxWithConstraints(modifier = modifier.background(colors.getValue("background"))) {
        // The font size that fits COLUMNS monospace characters across the width (a character is 0.6 em wide).
        val density = LocalDensity.current
        val fontPx = with(density) { (maxWidth.toPx() - 16.dp.toPx()) / (COLUMNS * CHAR_WIDTH_EM) }
        val fontSize = with(density) { fontPx.toSp() }
        val lineHeight = with(density) { (fontPx * LINE_HEIGHT_EM).toSp() }
        val style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = fontSize, lineHeight = lineHeight)
        val rows = (constraints.maxHeight / (fontPx * LINE_HEIGHT_EM)).toInt() + 1
        val keep = rows + 2
        LaunchedEffect(colors, animate) {
            if (!animate) {
                // A still screen of code.
                done.clear()
                repeat(keep) { done.add(KiwiCodeStream.styled(feed.next(), highlighter, colors)) }
                current = feed.next()
                typed = 0
                return@LaunchedEffect
            }
            var last = withFrameMillis { it }
            var budget = 0.0
            var pauseUntil = 0L
            // Each line gets its own speed: 2x to 3x the base speed.
            var lineSpeed = CHARS_PER_MS * (MIN_SPEEDUP + Random.nextDouble() * (MAX_SPEEDUP - MIN_SPEEDUP))
            var blinkAt = last
            while (true) {
                val now = withFrameMillis { it }
                val dt = now - last
                last = now
                if (now - blinkAt > BLINK_MS) {
                    cursorOn = !cursorOn
                    blinkAt = now
                }
                if (now < pauseUntil) continue
                val line = current
                // Indentation appears at once; the rest is typed at a jittery pace.
                if (typed == 0) typed = line.length - line.trimStart().length
                budget += dt * lineSpeed * (0.6 + Random.nextDouble() * 0.8)
                val step = budget.toInt()
                if (step > 0) {
                    budget -= step
                    typed = minOf(line.length, typed + step)
                }
                if (typed >= line.length) {
                    done.add(KiwiCodeStream.styled(line, highlighter, colors))
                    while (done.size > keep) done.removeAt(0)
                    current = feed.next()
                    typed = 0
                    budget = 0.0
                    pauseUntil = now + (if (line.isBlank()) BLANK_PAUSE_MS else LINE_PAUSE_MS) / 2
                    lineSpeed = CHARS_PER_MS * (MIN_SPEEDUP + Random.nextDouble() * (MAX_SPEEDUP - MIN_SPEEDUP))
                }
            }
        }
        // The newest line sits at the bottom; older lines grow upward past the top edge, which clips them.
        Box(modifier = Modifier.fillMaxSize().clipToBounds().padding(horizontal = 8.dp), contentAlignment = Alignment.BottomStart) {
            Column(modifier = Modifier.wrapContentHeight(align = Alignment.Bottom, unbounded = true)) {
                for (l in done) Text(l, style = style, color = colors.getValue("text"))
                if (animate) {
                    val partial = buildAnnotatedString {
                        append(KiwiCodeStream.styled(current.take(typed), highlighter.fork(), colors))
                        withStyle(SpanStyle(color = if (cursorOn) colors.getValue("cursor") else Color.Transparent)) { append("█") }
                    }
                    Text(partial, style = style, color = colors.getValue("text"))
                }
            }
        }
    }
}

private const val CHARS_PER_MS = 0.25
private const val MIN_SPEEDUP = 2.0
private const val MAX_SPEEDUP = 3.0
private const val LINE_PAUSE_MS = 25L
private const val BLANK_PAUSE_MS = 150L
private const val COLUMNS = 60
private const val CHAR_WIDTH_EM = 0.6f
private const val LINE_HEIGHT_EM = 1.3f
private const val BLINK_MS = 500L
