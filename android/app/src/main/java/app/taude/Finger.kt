// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.fragment.app.FragmentActivity
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator

/** Asks the phone who is holding it: by fingerprint or face, or by its own screen lock. */
object Finger {
    private const val NAME = "taude finger"

    /** One that can hold a key. A face that a photo might pass for can't. */
    fun can(context: Context) = BiometricManager.from(context).canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

    fun hasScreenLock(context: Context) = context.getSystemService(KeyguardManager::class.java).isDeviceSecure

    /** What this phone has, to be called by its name. */
    fun name(context: Context) = if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)) "fingerprint" else "face"

    /**
     * A key that opens for the fingerprints the phone knows now, and breaks for good when one is added. Somebody who
     * knows the phone's PIN can add a finger of their own, but gets into the app only with its code.
     */
    fun make(): Boolean = try {
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(NAME, KeyProperties.PURPOSE_ENCRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setUserAuthenticationRequired(true).setInvalidatedByBiometricEnrollment(true).build(),
            )
            generateKey()
        }
        true
    } catch (_: GeneralSecurityException) {
        false
    } catch (_: RuntimeException) {
        // The key store of some phones fails with its own.
        false
    }

    private fun cipher(): Cipher? = try {
        KeyStore.getInstance("AndroidKeyStore").run { load(null); getKey(NAME, null) }?.let { key -> Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) } }
    } catch (_: GeneralSecurityException) {
        null
    } catch (_: RuntimeException) {
        null
    }

    /** False once the fingerprints on the phone are others than before. */
    fun holds() = cipher() != null

    fun ask(activity: FragmentActivity, title: String, other: String, onPass: () -> Unit) {
        val cipher = cipher() ?: return
        prompt(activity) { result ->
            // The key really opened, not only the window of the phone.
            if (runCatching { result.cryptoObject?.cipher?.doFinal(ByteArray(16)) }.getOrNull() != null) onPass()
        }.authenticate(
            BiometricPrompt.PromptInfo.Builder().setTitle(title).setNegativeButtonText(other).setAllowedAuthenticators(BIOMETRIC_STRONG).setConfirmationRequired(false).build(),
            BiometricPrompt.CryptoObject(cipher),
        )
    }

    fun askScreen(activity: FragmentActivity, title: String, onPass: () -> Unit) =
        prompt(activity) { onPass() }.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(title).setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL).build())

    private fun prompt(activity: FragmentActivity, onPass: (BiometricPrompt.AuthenticationResult) -> Unit) =
        BiometricPrompt(activity, activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onPass(result)
        })
}
