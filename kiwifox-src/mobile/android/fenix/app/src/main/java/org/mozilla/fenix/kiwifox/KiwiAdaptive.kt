/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.kiwifox

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.concept.engine.EngineSession
import mozilla.components.concept.engine.webextension.MessageHandler
import mozilla.components.concept.engine.webextension.WebExtension
import mozilla.components.lib.state.ext.flowScoped
import mozilla.components.support.base.log.logger.Logger
import mozilla.components.support.ktx.kotlinx.coroutines.flow.filterChanged
import org.json.JSONObject
import org.mozilla.fenix.ext.components
import java.lang.ref.WeakReference

/**
 * The "Adaptive (website color)" theme: the toolbar and status bar take the color of the page in the
 * selected tab, as the desktop add-on Adaptive Tab Bar Color does.
 *
 * A built-in web extension (assets/extensions/kiwifox-adaptive) sends each page's color: its
 * `theme-color`, else the background at the top of the page. The color becomes a one-color desktop
 * theme (frame, toolbar, field, text) that ThemeConverter converts like an imported theme, so the text
 * keeps its contrast rules and the rest of the app follows through KiwiPalette. With no page color (a
 * new tab, a private tab, before the page answers) the theme shows Firefox's own toolbar colors.
 *
 * Everything here runs on the main thread.
 */
object KiwiAdaptive {
    const val THEME_ID = "kiwifox-adaptive"
    private const val NAME = "Adaptive (website color)"
    private const val SOURCE = "Toolbar in each website's color"
    private const val EXTENSION_ID = "adaptive@kiwifox.org"
    private const val EXTENSION_URL = "resource://android/assets/extensions/kiwifox-adaptive/"
    private const val MESSAGING_NAME = "KiwiFoxAdaptive"

    /** Firefox's own toolbar colors: the theme while there is no page color. */
    private const val BASE_LIGHT = 0xFFF9F9FB.toInt()
    private const val BASE_DARK = 0xFF2B2A33.toInt()

    /** Desktop's default text colors, light and dark. */
    private const val TEXT_ON_LIGHT = 0xFF15141A.toInt()
    private const val TEXT_ON_DARK = 0xFFFBFBFE.toInt()

    /** The address field: the toolbar color moved this far toward the text. */
    private const val FIELD_TINT = 0.12
    private const val CACHE_SIZE = 24

    private val main = Handler(Looper.getMainLooper())

    /** Page color by tab id; a tab without an entry has no color yet. */
    private val colors = HashMap<String, Int?>()
    private var selectedTab: String? = null
    private var selectedPrivate = false
    private var installed = false
    private var app: Context? = null
    private var activity = WeakReference<Activity>(null)

    private val cache = object : LinkedHashMap<Int, KiwiTheme>(CACHE_SIZE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, KiwiTheme>?) = size > CACHE_SIZE
    }
    private var baseTheme: KiwiTheme? = null

    /** The theme for the selected tab now. */
    fun currentTheme(): KiwiTheme = themeFor(if (selectedPrivate) null else selectedTab?.let { colors[it] })

    /** The theme for a page [color], or for no page color. */
    fun themeFor(color: Int?): KiwiTheme {
        if (color == null) {
            baseTheme?.let { return it }
            val light = convert(BASE_LIGHT)
            val dark = convert(BASE_DARK)
            return light.copy(dark = dark.dark).also { baseTheme = it }
        }
        val opaque = KiwiPalette.opaque(color)
        return cache.getOrPut(opaque) { convert(opaque) }
    }

    private fun convert(color: Int): KiwiTheme {
        val text = if (KiwiPalette.contrast(TEXT_ON_LIGHT, color) >= KiwiPalette.contrast(TEXT_ON_DARK, color)) {
            TEXT_ON_LIGHT
        } else {
            TEXT_ON_DARK
        }
        val field = KiwiPalette.opaque(KiwiPalette.mix(color, text, FIELD_TINT))
        val colors = JSONObject()
            .put("frame", hex(color))
            .put("toolbar", hex(color))
            .put("toolbar_text", hex(text))
            .put("toolbar_field", hex(field))
            .put("toolbar_field_text", hex(text))
            .put("icons", hex(text))
            .put("tab_selected", hex(color))
            .put("tab_text", hex(text))
            // The tab tray is in the page color too, so the selected tab's outline is the text color,
            // not Firefox's purple: it shows on every page color.
            .put("tab_line", hex(text))
        val manifest = JSONObject().put("name", NAME).put("theme", JSONObject().put("colors", colors))
        return ThemeConverter.convert(manifest, NAME).theme.copy(
            id = THEME_ID,
            name = NAME,
            source = SOURCE,
            builtIn = true,
            style = KiwiStyleSpec.EMPTY,
            header = emptyMap(),
        )
    }

    private fun hex(color: Int) = "#" + Integer.toHexString((color and 0xFFFFFF) or 0x1000000).substring(1).uppercase()

    private fun isSelected(context: Context) = KiwiThemeManager.selectedId(context) == THEME_ID

    /**
     * Called for the browser activity (KiwiThemeManager.applyToActivity): installs the extension once per
     * process and follows the selected tab.
     */
    fun attach(activity: Activity) {
        this.activity = WeakReference(activity)
        app = activity.applicationContext
        if (installed) return
        installed = true
        val core = activity.components.core
        core.engine.installBuiltInWebExtension(
            id = EXTENSION_ID,
            url = EXTENSION_URL,
            onSuccess = { extension -> main.post { registerHandlers(core.store, extension) } },
            onError = { throwable -> Logger.error("KiwiFox: adaptive color extension not installed", throwable) },
        )
        core.store.flowScoped(dispatcher = Dispatchers.Main) { flow ->
            flow.map { state ->
                Triple(state.selectedTab?.id, state.selectedTab?.content?.private == true, state.tabs.map { it.id }.toSet())
            }.distinctUntilChanged().collect { (id, isPrivate, ids) ->
                colors.keys.retainAll(ids)
                selectedTab = id
                selectedPrivate = isPrivate
                update()
            }
        }
    }

    // Whenever a tab gets an engine session, the content script in it can talk to us.
    private fun registerHandlers(store: BrowserStore, extension: WebExtension) {
        store.flowScoped(dispatcher = Dispatchers.Main) { flow ->
            flow.map { it.tabs }
                .filterChanged { it.engineState.engineSession }
                .collect { tab ->
                    val session = tab.engineState.engineSession ?: return@collect
                    if (!extension.hasContentMessageHandler(session, MESSAGING_NAME)) {
                        extension.registerContentMessageHandler(session, MESSAGING_NAME, PageColorHandler(tab.id))
                    }
                }
        }
    }

    private class PageColorHandler(private val tabId: String) : MessageHandler {
        override fun onMessage(message: Any, source: EngineSession?): Any {
            val value = (message as? JSONObject)?.optString("color").orEmpty()
            val color = if (value.length == 7 && value.startsWith("#")) {
                runCatching { android.graphics.Color.parseColor(value) }.getOrNull()
            } else {
                null
            }
            main.post { onColor(tabId, color) }
            // Needs to return something that is not null and not Unit (as in BrowserIcons).
            return ""
        }
    }

    private fun onColor(tabId: String, color: Int?) {
        if (colors.containsKey(tabId) && colors[tabId] == color) return
        colors[tabId] = color
        if (tabId == selectedTab) update()
    }

    /** Shows the selected tab's color when the adaptive theme is the selected one. */
    fun update() {
        val context = app ?: return
        if (!isSelected(context)) return
        val theme = currentTheme()
        if (KiwiThemeManager.current === theme) return
        KiwiThemeManager.showAdaptive(context, theme)
        activity.get()?.takeIf { !it.isFinishing && !it.isDestroyed }?.let { KiwiThemeManager.applyToActivity(it) }
    }
}
