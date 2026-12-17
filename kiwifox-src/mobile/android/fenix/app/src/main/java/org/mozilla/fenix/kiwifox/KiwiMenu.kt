/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.kiwifox

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import org.mozilla.fenix.R
import org.mozilla.fenix.components.menu.configuration.FenixMenuItem
import org.mozilla.fenix.components.menu.configuration.MenuSectionConfiguration
import org.mozilla.fenix.e2e.SystemInsetsPaddedFragment
import org.mozilla.fenix.ext.showToolbar
import org.mozilla.fenix.theme.FirefoxTheme

/**
 * The main menu's own settings (Settings > Customize > Menu): which items it shows, and how tightly it is laid
 * out. MenuFragment passes its sections through [filter] and draws the menu inside [MenuSize]
 * (both patched in by apply_kiwifox.py).
 */
object KiwiMenu {
    const val SETTINGS_KEY = "kiwifox_menu"
    internal const val SCREEN_TITLE = "Menu"
    private const val PREFS = "kiwifox_menu"
    private const val KEY_HIDDEN = "hidden"
    private const val KEY_SIZE = "size"

    /** How tightly the menu is laid out. */
    enum class Size(val label: String, val summary: String, val layout: Float, val text: Float) {
        DEFAULT("Default", "Firefox's own spacing", 1f, 1f),
        COMPACT("Compact", "Less space around items, slightly smaller text", 0.86f, 0.95f),
        DENSE("Dense", "As many items on screen as fit", 0.74f, 0.88f),
    }

    /** A menu item that can be turned off, under the heading it is listed with. */
    data class Entry(val key: String, val label: String, val group: String)

    private const val TOP = "Top row"
    private const val TOOLS = "Page tools"
    private const val MORE = "More (submenu)"
    private const val LIBRARY = "Library row"
    private const val OTHER = "Other"

    val entries = listOf(
        Entry("back", "Back", TOP),
        Entry("forward", "Forward", TOP),
        Entry("share", "Share", TOP),
        Entry("refresh", "Refresh", TOP),
        Entry("bookmark", "Bookmark page", TOOLS),
        Entry("find_in_page", "Find in page", TOOLS),
        Entry("desktop_site", "Desktop site", TOOLS),
        Entry("extensions", "Extensions", TOOLS),
        Entry("reader_view", "Customize reader view", TOOLS),
        Entry("vpn", "VPN", TOOLS),
        Entry("more", "More (the whole submenu)", MORE),
        Entry("translate", "Translate page", MORE),
        Entry("summarize", "Summarize page", MORE),
        Entry("move_to_normal", "Move to normal tabs", MORE),
        Entry("report_site", "Report broken site", MORE),
        Entry("shortcut", "Add to shortcuts", MORE),
        Entry("home_screen", "Add to Home screen", MORE),
        Entry("tab_group", "Add to tab group", MORE),
        Entry("collection", "Save to collection", MORE),
        Entry("open_in_app", "Open in app", MORE),
        Entry("save_pdf", "Save as PDF", MORE),
        Entry("print", "Print", MORE),
        Entry("history", "History", LIBRARY),
        Entry("bookmarks", "Bookmarks", LIBRARY),
        Entry("downloads", "Downloads", LIBRARY),
        Entry("passwords", "Passwords", LIBRARY),
        Entry("account", "Account (sign in and sync)", OTHER),
        Entry("customize_homepage", "Customize homepage (home menu)", OTHER),
        Entry("new_tab", "New tab", OTHER),
        Entry("new_private_tab", "New private tab", OTHER),
        Entry("quit", "Quit", OTHER),
        Entry("default_browser", "Set as default browser banner", OTHER),
    )

    /** The key of each item that can be turned off; Settings and the items of other apps have none. */
    private fun keyOf(item: FenixMenuItem): String? = when (item) {
        FenixMenuItem.Back -> "back"
        FenixMenuItem.Forward -> "forward"
        FenixMenuItem.Share -> "share"
        FenixMenuItem.Refresh -> "refresh"
        FenixMenuItem.Bookmark -> "bookmark"
        FenixMenuItem.FindInPage -> "find_in_page"
        FenixMenuItem.DesktopSite -> "desktop_site"
        FenixMenuItem.Extensions -> "extensions"
        FenixMenuItem.CustomizeReaderView -> "reader_view"
        FenixMenuItem.IPProtection -> "vpn"
        is FenixMenuItem.More -> "more"
        FenixMenuItem.Translate -> "translate"
        FenixMenuItem.SummarizePage -> "summarize"
        FenixMenuItem.MoveToNormalTabs -> "move_to_normal"
        FenixMenuItem.ReportBrokenSite -> "report_site"
        FenixMenuItem.Shortcut -> "shortcut"
        FenixMenuItem.AddToHomeScreen -> "home_screen"
        FenixMenuItem.TabGroup -> "tab_group"
        FenixMenuItem.SaveToCollection -> "collection"
        FenixMenuItem.OpenInApp -> "open_in_app"
        FenixMenuItem.SaveAsPdf -> "save_pdf"
        FenixMenuItem.Print -> "print"
        FenixMenuItem.History -> "history"
        FenixMenuItem.Bookmarks -> "bookmarks"
        FenixMenuItem.Downloads -> "downloads"
        FenixMenuItem.Passwords -> "passwords"
        FenixMenuItem.MozillaAccount -> "account"
        FenixMenuItem.CustomizeHomepage -> "customize_homepage"
        FenixMenuItem.NewTab -> "new_tab"
        FenixMenuItem.NewPrivateTab -> "new_private_tab"
        FenixMenuItem.Quit -> "quit"
        FenixMenuItem.DefaultBrowserBanner -> "default_browser"
        else -> null
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hidden(context: Context): Set<String> = prefs(context).getStringSet(KEY_HIDDEN, null).orEmpty().toSet()

    fun setHidden(context: Context, hidden: Set<String>) = prefs(context).edit().putStringSet(KEY_HIDDEN, hidden).apply()

    fun size(context: Context): Size =
        prefs(context).getString(KEY_SIZE, null)?.let { name -> Size.entries.firstOrNull { it.name == name } } ?: Size.DEFAULT

    fun setSize(context: Context, size: Size) = prefs(context).edit().putString(KEY_SIZE, size.name).apply()

    /** [sections] without the items turned off; a section left empty, or a More left empty, goes too. */
    fun filter(context: Context, sections: List<MenuSectionConfiguration>): List<MenuSectionConfiguration> {
        val hidden = hidden(context)
        if (hidden.isEmpty()) return sections
        return sections.mapNotNull { section ->
            val items = section.items.mapNotNull { keep(it, hidden) }
            if (items.isEmpty()) null else section.copy(items = items)
        }
    }

    private fun keep(item: FenixMenuItem, hidden: Set<String>): FenixMenuItem? {
        if (keyOf(item)?.let { it in hidden } == true) return null
        if (item is FenixMenuItem.More) {
            val shown = item.subMenuItems.filter { sub -> keyOf(sub)?.let { it !in hidden } ?: true }
            return if (shown.isEmpty()) null else FenixMenuItem.More(shown)
        }
        return item
    }

    /**
     * [content] laid out at the chosen [Size]: spacing and icons scale by its layout factor, text by its own
     * (smaller) one, so text stays readable while the rows close up.
     */
    @Composable
    fun MenuSize(content: @Composable () -> Unit) {
        val context = LocalContext.current
        val size = remember { size(context) }
        if (size == Size.DEFAULT) {
            content()
            return
        }
        val base = LocalDensity.current
        CompositionLocalProvider(
            LocalDensity provides Density(base.density * size.layout, base.fontScale * size.text / size.layout),
        ) {
            content()
        }
    }

    /** Wires the Settings entry (added to customization_preferences.xml by apply_kiwifox.py) to [KiwiMenuFragment]. */
    internal fun bindPreference(fragment: PreferenceFragmentCompat) {
        val preference = fragment.findPreference<Preference>(SETTINGS_KEY) ?: return
        preference.setOnPreferenceClickListener {
            fragment.findNavController().navigate(R.id.kiwiMenuFragment)
            true
        }
    }

    @Composable
    internal fun MenuScreen(context: Context) {
        var chosen by remember { mutableStateOf(size(context)) }
        var off by remember { mutableStateOf(hidden(context)) }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
        ) {
            Heading("Size")
            Size.entries.forEach { option ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            chosen = option
                            setSize(context, option)
                        }
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(option.label, style = MaterialTheme.typography.bodyLarge)
                        Text(option.summary, style = MaterialTheme.typography.bodySmall)
                    }
                    RadioButton(selected = chosen == option, onClick = null)
                }
            }

            Heading("Items")
            Text(
                "Turn off what you do not use. Items also show only when they apply to the page. Settings " +
                    "always stays in the menu.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            entries.groupBy { it.group }.forEach { (group, items) ->
                Text(
                    group,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
                )
                items.forEach { entry ->
                    val shown = entry.key !in off
                    val toggle = {
                        off = if (shown) off + entry.key else off - entry.key
                        setHidden(context, off)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = toggle)
                            .padding(horizontal = 16.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(entry.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        Switch(checked = shown, onCheckedChange = { toggle() })
                    }
                }
            }

            Row(
                modifier = Modifier.padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        off = emptySet()
                        setHidden(context, off)
                        chosen = Size.DEFAULT
                        setSize(context, Size.DEFAULT)
                    },
                ) { Text("Reset to Firefox's menu") }
            }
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

/** Settings > Customize > Menu. */
class KiwiMenuFragment : Fragment(), SystemInsetsPaddedFragment {
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { FirefoxTheme { KiwiMenu.MenuScreen(requireContext().applicationContext) } }
        }

    override fun onResume() {
        super.onResume()
        showToolbar(KiwiMenu.SCREEN_TITLE)
    }
}
