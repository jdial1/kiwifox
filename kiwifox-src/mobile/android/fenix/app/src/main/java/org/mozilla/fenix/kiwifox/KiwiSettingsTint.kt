/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.kiwifox

import android.app.Activity
import android.os.Bundle
import android.view.View
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import androidx.preference.PreferenceFragmentCompat
import java.util.WeakHashMap

/**
 * Brings the theme to every fragment of the browser activity: each fragment's views, and the dialog of a
 * dialog fragment, are handed to [KiwiViewTint] when created and resumed, and kept tinted as they lay out.
 *
 * Fenix's classic settings screens (androidx.preference) also get the theme's page color as their
 * background, the same `background` role the Compose screens and menus use (an AMO theme's toolbar color),
 * and the navigation bar follows that page while Settings is open. Not desktop's new tab colors (`ntp_*`):
 * most themes leave those unset, and the screens then showed Firefox's stock gray under a themed app bar.
 * KiwiFox's own entries in Settings (update, history and Chrome import) are connected here as well.
 */
internal object KiwiSettingsTint : FragmentManager.FragmentLifecycleCallbacks() {
    private const val LIGHT_LUMINANCE = 0.5
    private val registered = WeakHashMap<Activity, Unit>()

    fun register(activity: Activity) {
        val fa = activity as? FragmentActivity ?: return
        if (registered.containsKey(activity)) return
        registered[activity] = Unit
        fa.supportFragmentManager.registerFragmentLifecycleCallbacks(this, true)
    }

    override fun onFragmentViewCreated(fm: FragmentManager, f: Fragment, v: View, savedInstanceState: Bundle?) {
        tint(f)
    }

    override fun onFragmentStarted(fm: FragmentManager, f: Fragment) {
        if (f is DialogFragment) f.dialog?.window?.decorView?.let { runCatching { KiwiViewTint.watch(it) } }
    }

    override fun onFragmentResumed(fm: FragmentManager, f: Fragment) {
        tint(f)
    }

    /** Leaving the settings: once no settings screen is resumed, the activity's own bar colors come back. */
    override fun onFragmentPaused(fm: FragmentManager, f: Fragment) {
        if (f !is PreferenceFragmentCompat) return
        val activity = f.activity ?: return
        activity.window.decorView.post {
            if (activity.isFinishing || activity.isDestroyed) return@post
            if (!settingsResumed(activity.supportFragmentManager)) runCatching { KiwiThemeManager.applyToActivity(activity) }
        }
    }

    private fun settingsResumed(fm: FragmentManager): Boolean = fm.fragments.any {
        (it is PreferenceFragmentCompat && it.isResumed) || (it.isAdded && settingsResumed(it.childFragmentManager))
    }

    private fun tint(f: Fragment) {
        if (f is PreferenceFragmentCompat) {
            runCatching { bindUpdatePreference(f) }
            runCatching { bindHistoryImportPreference(f) }
            runCatching { bindShareImportPreference(f) }
            runCatching { KiwiMenu.bindPreference(f) }
            runCatching { KiwiWallpaper.bindPreference(f) }
        }
        val root = f.view ?: return
        val activity = f.activity ?: return
        val palette = KiwiViewTint.palette(activity) ?: return
        if (f is PreferenceFragmentCompat) {
            palette["background"]?.let { page ->
                val background = KiwiPalette.opaque(page)
                root.setBackgroundColor(background)
                f.listView?.setBackgroundColor(background)
                KiwiStatusBar.applyNavigationBar(activity, background)
                WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                    .isAppearanceLightNavigationBars = ColorUtils.calculateLuminance(background) > LIGHT_LUMINANCE
            }
        }
        runCatching { KiwiViewTint.watch(root) }
    }
}
