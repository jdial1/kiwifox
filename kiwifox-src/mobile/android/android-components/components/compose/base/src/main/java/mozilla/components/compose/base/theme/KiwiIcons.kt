/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package mozilla.components.compose.base.theme

import android.content.Context
import android.graphics.drawable.Drawable
import androidx.annotation.DrawableRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/**
 * KiwiFox: a theme's own toolbar icons (from a userChrome.css theme's `list-style-image`). The app sets
 * [provider]; the toolbar asks [drawable] before it loads one of its own icons, by the icon's resource
 * name (`mozac_ic_back_24` ...). With no provider, or no icon for that name, Firefox's icon is used.
 */
object KiwiIcons {
    /** Returns the theme's icon for a resource entry name, or null for Firefox's own. */
    @Volatile
    var provider: ((Context, String) -> Drawable?)? = null
        private set

    /** Changes with every new [provider], so remembered icons are made again. */
    var version by mutableIntStateOf(0)
        private set

    fun setProvider(value: ((Context, String) -> Drawable?)?) {
        provider = value
        version++
    }

    /** The theme's icon in place of the drawable [id], or null. */
    fun drawable(context: Context, @DrawableRes id: Int): Drawable? {
        val p = provider ?: return null
        val name = runCatching { context.resources.getResourceEntryName(id) }.getOrNull() ?: return null
        return runCatching { p(context, name) }.getOrNull()
    }
}
