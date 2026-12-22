/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.kiwifox

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * KiwiFox's change log: every release on GitHub (github.com/jdial1/kiwifox/releases), newest first, with
 * its build number, Firefox version, date and the KiwiFox changes in it (the "- " lines that
 * tools/release.sh and the GitHub workflow write into each release's notes). Opened from Settings >
 * KiwiFox updates; "Check for updates" there does what the row used to do.
 */
internal object KiwiChangelog {
    private const val RELEASES_URL = "https://api.github.com/repos/${KiwiUpdater.REPOSITORY}/releases?per_page=40"
    private const val TIMEOUT_MS = 15_000
    private const val TAG_PREFIX = "build-"
    private const val PADDING_DP = 22
    private const val HEADING_SIZE = 1.1f

    /** One release; [changes] are (level, text): 0 for a change, 1 for a detail of the change above it. */
    class Entry(val number: Long, val firefox: String, val date: String, val changes: List<Pair<Int, String>>)

    @Volatile private var loading = false

    /** Loads the releases off the main thread, then shows them; a failure says so in a toast. */
    fun show(activity: Activity) {
        if (loading) return
        loading = true
        Thread({
            val result = runCatching { fetch() }
            loading = false
            Handler(Looper.getMainLooper()).post {
                if (activity.isFinishing || activity.isDestroyed) return@post
                result.onSuccess { dialog(activity, it) }
                    .onFailure { KiwiToast.show(activity, "Couldn't load the change log: ${it.message}") }
            }
        }, "KiwiFox change log").start()
    }

    private fun fetch(): List<Entry> {
        val connection = (URL(RELEASES_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "KiwiFox-updater")
        }
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) error("GitHub answered ${connection.responseCode}")
            return parse(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
    }

    /** GitHub's release list as entries, newest build first; drafts and non-build tags are left out. */
    fun parse(json: String): List<Entry> {
        val array = JSONArray(json)
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val shown = DateFormat.getDateInstance(DateFormat.MEDIUM)
        return (0 until array.length()).mapNotNull { i ->
            val release = array.optJSONObject(i) ?: return@mapNotNull null
            if (release.optBoolean("draft")) return@mapNotNull null
            val number = release.optString("tag_name").removePrefix(TAG_PREFIX).toLongOrNull() ?: return@mapNotNull null
            val firefox = Regex("\\(Firefox ([0-9.]+)\\)").find(release.optString("name"))?.groupValues?.get(1).orEmpty()
            val date = runCatching { shown.format(iso.parse(release.optString("published_at"))!!) }.getOrDefault("")
            val changes = release.optString("body").lines().mapNotNull { line ->
                val trimmed = line.trimStart()
                if (!trimmed.startsWith("- ") && !trimmed.startsWith("* ")) return@mapNotNull null
                (if (line.length - trimmed.length >= 2) 1 else 0) to trimmed.drop(2).trim()
            }
            Entry(number, firefox, date, changes)
        }.sortedByDescending { it.number }
    }

    /**
     * The note on Firefox for [entry]: "Firefox updated to X (from Y)" when it moved to a new Firefox
     * release since the [older] build, else "On Firefox X"; null when the version is unknown.
     */
    fun firefoxNote(entry: Entry, older: Entry?): String? {
        val now = entry.firefox.takeIf { it.isNotEmpty() } ?: return null
        val before = older?.firefox?.takeIf { it.isNotEmpty() }
        return if (before != null && before != now) "Firefox updated to $now (from $before)" else "On Firefox $now"
    }

    private fun dialog(activity: Activity, entries: List<Entry>) {
        val installed = KiwiUpdater.current(activity).number
        val text = SpannableStringBuilder()
        if (entries.isEmpty()) text.append("No releases yet.")
        for ((i, entry) in entries.withIndex()) {
            if (text.isNotEmpty()) text.append("\n\n")
            val tag = when {
                entry.number == installed -> "  · installed"
                entry.number > installed && installed != 0L -> "  · new"
                else -> ""
            }
            val start = text.length
            text.append("Build ${entry.number}$tag")
            text.setSpan(StyleSpan(Typeface.BOLD), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.setSpan(RelativeSizeSpan(HEADING_SIZE), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (entry.date.isNotEmpty()) text.append("\n").append(entry.date)
            // Firefox itself (Mozilla's release this build is made on) apart from KiwiFox's own changes.
            firefoxNote(entry, entries.getOrNull(i + 1))?.let { note ->
                val noteStart = text.length + 1
                text.append("\n").append(note)
                text.setSpan(StyleSpan(Typeface.ITALIC), noteStart, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (entry.changes.isEmpty()) {
                text.append("\nNo KiwiFox changes")
            } else {
                text.append("\nKiwiFox changes:")
                for ((level, change) in entry.changes) text.append(if (level == 0) "\n• " else "\n      ◦ ").append(change)
            }
        }
        val pad = (PADDING_DP * activity.resources.displayMetrics.density).toInt()
        val body = TextView(activity).apply {
            setText(text)
            setTextIsSelectable(true)
            setPadding(pad, pad / 2, pad, pad / 2)
            setLineSpacing(0f, 1.15f)
        }
        AlertDialog.Builder(activity)
            .setTitle("KiwiFox change log")
            .setView(ScrollView(activity).apply { addView(body) })
            .setPositiveButton(if (KiwiUpdater.available != null) "Update" else "Check for updates") { _, _ -> KiwiUpdater.startUpdate(activity) }
            .setNegativeButton("Close", null)
            .show()
    }
}
