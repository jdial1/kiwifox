/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.kiwifox

import android.view.View
import android.view.WindowManager
import java.lang.reflect.InvocationHandler
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy

/**
 * Sees every dialog, bottom sheet, menu and popup window the browser opens, so [KiwiViewTint] can theme
 * them: Firefox builds many of them (confirmations, pickers, context menus) with platform and Material
 * builders that no theme hook reaches.
 *
 * HomeActivity (patched) hands out this wrapper as its `WINDOW_SERVICE`; dialogs and popup windows get
 * their window manager from their context, which leads to the activity. The wrapper is a dynamic proxy:
 * every call, including methods newer than this code, goes to the real window manager unchanged; only
 * `addView` is also observed, to tint the new window's views. The activity's own window does not pass
 * through it, and nothing is drawn or added.
 */
internal object KiwiWindows {
    /** A new wrapper per call: holding one would keep the activity's window manager (and the activity) alive. */
    fun wrap(service: Any?): Any? {
        val real = service as? WindowManager ?: return service
        if (Proxy.isProxyClass(real.javaClass)) return real
        val handler = InvocationHandler { _, method, args ->
            if (method.name == "addView" && args != null && args.isNotEmpty()) {
                (args[0] as? View)?.let { view -> runCatching { KiwiViewTint.watch(view) } }
            }
            try {
                if (args == null) method.invoke(real) else method.invoke(real, *args)
            } catch (e: InvocationTargetException) {
                throw e.targetException ?: e
            }
        }
        return Proxy.newProxyInstance(WindowManager::class.java.classLoader, arrayOf(WindowManager::class.java), handler)
    }
}
