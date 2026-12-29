package com.vlogcam.app

import android.app.Activity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/** Hides the clock, notifications and navigation bar. A swipe from the edge shows them briefly. */
fun Activity.fullScreen() {
    fun hide() = WindowCompat.getInsetsController(window, window.decorView).run {
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        hide(WindowInsetsCompat.Type.systemBars())
    }
    hide()
    // hide again after dialogs, permission prompts or switching apps
    window.decorView.viewTreeObserver.addOnWindowFocusChangeListener { if (it) hide() }
}
