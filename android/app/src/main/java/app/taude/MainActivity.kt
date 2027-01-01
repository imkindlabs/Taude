// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import androidx.compose.runtime.remember
import app.taude.ui.LockPage
import app.taude.ui.Shut
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager.LayoutParams
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.taude.line.LinkCode
import app.taude.ui.TaudeScreen
import app.taude.ui.FallenPage
import app.taude.ui.Framed
import app.taude.ui.LinkSheet
import app.taude.ui.LocalHub
import app.taude.ui.Look
import app.taude.ui.Staged
import app.taude.ui.look

class MainActivity : FragmentActivity() {
    private val hub get() = (application as TaudeApp).hub

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        // Before the first picture, so nothing jumps; the colours of the signs follow with the look.
        enableEdgeToEdge()
        setContent {
            val settings by hub.settings.collectAsStateWithLifecycle()
            Look(settings.look, settings.corners, settings.haptics) {
                val dark = look.dark
                LaunchedEffect(dark) {
                    val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    enableEdgeToEdge(style, style)
                }
                val hide = hub.guard.lock.collectAsStateWithLifecycle().value?.hide == true
                LaunchedEffect(hide) {
                    if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!hide)
                    else window.setFlags(if (hide) LayoutParams.FLAG_SECURE else 0, LayoutParams.FLAG_SECURE)
                }
                CompositionLocalProvider(LocalHub provides hub) {
                    // Nothing is built before somebody was let in. After that the pages stay as they were left, unseen
                    // and out of reach, so that unlocking only has to lift the lid.
                    val locked = hub.guard.locked
                    var entered by remember { mutableStateOf(!locked) }
                    if (!locked) entered = true
                    if (entered) Shut(locked) {
                        if (hub.careful.collectAsStateWithLifecycle().value) FallenPage(hub) else Framed(hub) { Staged(hub.stage) { TaudeScreen(hub) } }
                    }
                    LockPage(hub.guard) { moveTaskToBack(true) }
                }
            }
        }
        if (savedInstanceState == null) take(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    override fun onStart() {
        super.onStart()
        hub.guard.back()
        hub.inFront.value = true
        hub.nudge()
    }

    override fun onResume() {
        super.onResume()
        // What was opened over the app did not always cover all of it.
        hub.guard.errand = false
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        hub.focused.value = hasFocus
    }

    override fun onStop() {
        super.onStop()
        if (isChangingConfigurations) return
        hub.guard.leave()
        hub.inFront.value = false
        hub.leaving()
    }

    /** Another app needs the memory. A model takes the largest part of it, and comes back with the next message. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) hub.phone.ease()
    }

    /** Everything the app opens to get something back comes through here: pictures, files, the camera. */
    @Suppress("OVERRIDE_DEPRECATION")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        hub.guard.errand = true
        @Suppress("DEPRECATION")
        super.startActivityForResult(intent, requestCode, options)
    }

    /** What other apps, notifications and shortcuts hand over. */
    private fun take(intent: Intent) {
        val link = intent.data
        when {
            intent.action == Intent.ACTION_VIEW && link?.scheme == "taude" -> LinkCode.read(link.toString())?.let { code ->
                hub.stage.closeAll()
                hub.stage.open { LinkSheet(hub, it, scanned = code) }
            }
            intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_SEND_MULTIPLE -> shared(intent)
            intent.hasExtra(OPEN) -> hub.openFrom(intent.getStringExtra(OPEN).orEmpty(), intent.getBooleanExtra(CODE, false))
            intent.hasExtra(CLOUD) -> hub.toCloud()
            intent.hasExtra(TAB) -> hub.newOn(intent.getStringExtra(TAB).orEmpty())
        }
    }

    private fun shared(intent: Intent) {
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)
        val files = if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
            androidx.core.content.IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java) ?: emptyList()
        } else listOfNotNull(androidx.core.content.IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
        hub.takeShared(text, files)
    }

    companion object {
        const val OPEN = "app.taude.OPEN"
        const val CODE = "app.taude.CODE"
        const val TAB = "app.taude.TAB"
        const val CLOUD = "app.taude.CLOUD"
    }
}
