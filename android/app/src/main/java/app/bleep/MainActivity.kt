// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep

import android.os.SystemClock
import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bleep.line.LinkCode
import app.bleep.ui.BleepScreen
import app.bleep.ui.FallenPage
import app.bleep.ui.LinkSheet
import app.bleep.ui.LocalHub
import app.bleep.ui.Look
import app.bleep.ui.Mascot
import app.bleep.ui.Staged
import app.bleep.ui.Type
import app.bleep.ui.WideButton
import app.bleep.ui.Words
import app.bleep.ui.look

class MainActivity : FragmentActivity() {
    private val hub get() = (application as BleepApp).hub
    private var locked by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        // Before the first picture, so nothing jumps; the colours of the signs follow with the look.
        enableEdgeToEdge()
        locked = hub.settings.value.lock && !hub.unlocked
        setContent {
            val settings by hub.settings.collectAsStateWithLifecycle()
            Look(settings.look, settings.haptics) {
                val dark = look.dark
                LaunchedEffect(dark) {
                    val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    enableEdgeToEdge(style, style)
                }
                LaunchedEffect(settings.lock) {
                    // The picture among the recent apps stays empty as well.
                    val secret = android.view.WindowManager.LayoutParams.FLAG_SECURE
                    window.setFlags(if (settings.lock) secret else 0, secret)
                    // Whoever switches it on is already in.
                    if (settings.lock && !locked) hub.unlocked = true
                }
                CompositionLocalProvider(LocalHub provides hub) {
                    if (locked) {
                        LaunchedEffect(Unit) { unlock() }
                        Box(Modifier.fillMaxSize().background(look.page), Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Mascot("sleep", 85.dp)
                                Words("Bleep is locked", Modifier.padding(top = 20.dp, bottom = 20.dp), Type.head)
                                WideButton("Unlock", ::unlock)
                            }
                        }
                    } else if (hub.careful.collectAsStateWithLifecycle().value) FallenPage(hub)
                    else Staged(hub.stage) { BleepScreen(hub) }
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
        hub.inFront.value = true
        hub.nudge()
        // A quick look at another app does not lock.
        if (hub.settings.value.lock && hub.leftAt > 0 && SystemClock.elapsedRealtime() - hub.leftAt > LOCK_AFTER_MS) {
            hub.unlocked = false
            locked = true
        }
    }

    override fun onStop() {
        super.onStop()
        if (isChangingConfigurations) return
        hub.leftAt = SystemClock.elapsedRealtime()
        hub.inFront.value = false
        hub.leaving()
    }

    /** Another app needs the memory. A model takes the largest part of it, and comes back with the next message. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) hub.phone.ease()
    }

    private fun unlock() {
        if (!getSystemService(KeyguardManager::class.java).isDeviceSecure) {
            // Taking the phone's own lock away already asked for its code; now there is none left to ask for.
            hub.set { it.copy(lock = false) }
            open()
            hub.stage.say("Your phone has no screen lock any more, so Bleep's lock is off")
            return
        }
        val ask = BiometricPrompt(this, mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                open()
            }
        })
        ask.authenticate(
            BiometricPrompt.PromptInfo.Builder().setTitle("Unlock Bleep")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL).build(),
        )
    }

    private fun open() {
        hub.unlocked = true
        locked = false
    }

    /** What other apps, notifications and shortcuts hand over. */
    private fun take(intent: Intent) {
        val link = intent.data
        when {
            intent.action == Intent.ACTION_VIEW && link?.scheme == "bleep" -> LinkCode.read(link.toString())?.let { code ->
                hub.stage.closeAll()
                hub.stage.open { LinkSheet(hub, it, scanned = code) }
            }
            intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_SEND_MULTIPLE -> shared(intent)
            intent.hasExtra(OPEN) -> hub.openFrom(intent.getStringExtra(OPEN).orEmpty(), intent.getBooleanExtra(CODE, false))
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
        const val OPEN = "app.bleep.OPEN"
        const val CODE = "app.bleep.CODE"
        const val TAB = "app.bleep.TAB"
        private const val LOCK_AFTER_MS = 60_000L
    }
}
