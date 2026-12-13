package com.loopverb.app

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.viewModels
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import android.graphics.Color

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    // The app is always dark. Tell everything inside it the phone is in night mode, so libraries that follow the
    // system setting (the liquid-glass library does) don't switch to a pale look when the phone is in light mode.
    private var dark = true

    override fun attachBaseContext(newBase: Context) {
        val systemNight = (newBase.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        dark = Settings.isDark(newBase, systemNight)
        val forced = Configuration(newBase.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or (if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
        }
        super.attachBaseContext(newBase.createConfigurationContext(forced))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app is always dark, so the status/nav bar icons must always be light,
        // even when the phone itself is in light mode (default would pick dark icons = invisible).
        enableEdgeToEdge(
            statusBarStyle = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        if (!dark) window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFFF6F2FA.toInt()))
        // Only on a fresh start, so rotating the screen doesn't import the same share twice.
        if (savedInstanceState == null) handleShare(intent)
        setContent {
            LoopverbTheme(dark) { LoopverbApp(vm) }
        }
    }

    // App already open (singleTask): a new share arrives here.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    private fun handleShare(intent: Intent?) {
        // A tapped Loopverb song link (loopverb://song/… or a web page forwarding #lv=…).
        if (intent?.action == Intent.ACTION_VIEW && intent.data != null) { vm.openShare(intent.dataString); return }
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            vm.importShared(intent.getStringExtra(Intent.EXTRA_TEXT))
        }
    }
}
