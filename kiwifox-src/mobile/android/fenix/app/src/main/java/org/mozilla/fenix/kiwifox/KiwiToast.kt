/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.kiwifox

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * KiwiFox's short messages ("Couldn't check for updates", "KiwiFox is up to date") in the theme's
 * colors. Android draws a system Toast itself (Android 11+ ignores the app's styling), so inside the
 * browser the message is a small bar drawn by KiwiFox over the bottom of the screen, in the theme's
 * inverse colors like a snackbar, and read out by accessibility services. Without a visible browser
 * window it falls back to a system Toast.
 */
internal object KiwiToast {
    private const val SHOW_MS = 3500L
    private const val FADE_MS = 180L
    private const val CORNER_DP = 8f
    private const val PAD_H_DP = 16f
    private const val PAD_V_DP = 12f
    private const val MARGIN_DP = 24f
    private const val BOTTOM_DP = 88f
    private const val ELEVATION_DP = 6f
    private const val TEXT_SP = 14f
    private const val FALLBACK_BACKGROUND = -0xd4d5cd // #2B2A33, Firefox's dark surface
    private const val FALLBACK_TEXT = -0x1 // white

    fun show(context: Context, text: String) {
        val activity = context.findKiwiActivity()
        val decor = activity?.window?.decorView as? ViewGroup
        if (activity == null || decor == null || activity.isFinishing || !decor.isAttachedToWindow) {
            Toast.makeText(context.applicationContext, text, Toast.LENGTH_LONG).show()
            return
        }
        val palette = KiwiViewTint.palette(activity)
        val background = palette?.get("inverseSurface") ?: FALLBACK_BACKGROUND
        val foreground = KiwiPalette.readable(palette?.get("inverseOnSurface") ?: FALLBACK_TEXT, listOf(background), KiwiPalette.TEXT_CONTRAST)
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, activity.resources.displayMetrics)

        val view = TextView(activity).apply {
            this.text = text
            setTextColor(foreground)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_SP)
            setPadding(dp(PAD_H_DP).toInt(), dp(PAD_V_DP).toInt(), dp(PAD_H_DP).toInt(), dp(PAD_V_DP).toInt())
            this.background = GradientDrawable().apply {
                cornerRadius = dp(CORNER_DP)
                setColor(background)
            }
            elevation = dp(ELEVATION_DP)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            alpha = 0f
        }
        val navigation = ViewCompat.getRootWindowInsets(decor)?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
        val params = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
        ).apply {
            leftMargin = dp(MARGIN_DP).toInt()
            rightMargin = dp(MARGIN_DP).toInt()
            bottomMargin = navigation + dp(BOTTOM_DP).toInt()
        }
        decor.addView(view, params)
        view.animate().alpha(1f).setDuration(FADE_MS).start()
        view.postDelayed({
            view.animate().alpha(0f).setDuration(FADE_MS).withEndAction { (view.parent as? ViewGroup)?.removeView(view) }.start()
        }, SHOW_MS)
    }
}
