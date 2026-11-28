package com.example.security

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

class SecurityVault(
    context: Context,
    private val elapsedRealtimeProvider: () -> Long = { SystemClock.elapsedRealtime() },
    private val epochTimeProvider: () -> Long = { System.currentTimeMillis() },
    private val useKeystoreEncryption: Boolean = true,
) {
    private val prefs: SharedPreferences = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val secureRandom = SecureRandom()

    fun isOnboardingCompleted(): Boolean = prefs.getBoolean(KEY_ONBOARDING_DONE, false)

    fun setOnboardingCompleted(completed: Boolean) {
        prefs.edit().putBoolean(KEY_ONBOARDING_DONE, completed).apply()
    }

    fun isPinConfigured(): Boolean =
        !prefs.getString(KEY_PIN_HASH, null).isNullOrEmpty() &&
            !prefs.getString(KEY_PIN_SALT, null).isNullOrEmpty()

    fun isBiometricEnabled(): Boolean = prefs.getBoolean(KEY_BIOMETRIC_ENABLED, false)

    fun setBiometricEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BIOMETRIC_ENABLED, enabled).apply()
    }

    fun isSettingsLockEnabled(): Boolean = prefs.getBoolean(KEY_SETTINGS_LOCK_ENABLED, true)

    fun setSettingsLockEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SETTINGS_LOCK_ENABLED, enabled).apply()
    }

    fun getOrCreateDatabaseKey(): ByteArray {
        val existing = prefs.getString(KEY_WRAPPED_DB_KEY, null)
        if (!existing.isNullOrEmpty()) {
            return unwrapBytes(existing)
        }
        val rawKey = ByteArray(32)
        secureRandom.nextBytes(rawKey)
        val wrapped = wrapBytes(rawKey)
        prefs.edit().putString(KEY_WRAPPED_DB_KEY, wrapped).apply()
        return rawKey
    }

    fun setPin(pin: String): Boolean {
        if (!isValidPinFormat(pin)) return false
        val salt = ByteArray(SALT_BYTES)
        secureRandom.nextBytes(salt)
        val hash = pbkdf2(pin.toCharArray(), salt, PIN_ITERATIONS)
        prefs.edit()
            .putString(KEY_PIN_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(KEY_PIN_HASH, Base64.encodeToString(hash, Base64.NO_WRAP))
            .putInt(KEY_FAILED_ATTEMPTS, 0)
            .putLong(KEY_LOCKOUT_UNTIL_ELAPSED, 0L)
            .putLong(KEY_LOCKOUT_UNTIL_EPOCH, 0L)
            .apply()
        hash.fill(0)
        return true
    }

    sealed class PinCheckResult {
        data object Verified : PinCheckResult()
        data object NotConfigured : PinCheckResult()
        data class Invalid(val attemptsRemainingBeforeLockout: Int) : PinCheckResult()
        data class LockedOut(val remainingSeconds: Long) : PinCheckResult()
    }

    fun remainingPinLockoutSeconds(): Long {
        val nowElapsed = elapsedRealtimeProvider()
        val nowEpoch = epochTimeProvider()
        val untilElapsed = prefs.getLong(KEY_LOCKOUT_UNTIL_ELAPSED, 0L)
        val untilEpoch = prefs.getLong(KEY_LOCKOUT_UNTIL_EPOCH, 0L)
        val elapsedRem = if (untilElapsed > nowElapsed) (untilElapsed - nowElapsed + 999L) / 1000L else 0L
        val epochRem = if (untilEpoch > nowEpoch) (untilEpoch - nowEpoch + 999L) / 1000L else 0L
        return maxOf(elapsedRem, epochRem)
    }

    fun verifyPin(candidatePin: String): PinCheckResult {
        val saltB64 = prefs.getString(KEY_PIN_SALT, null)
        val hashB64 = prefs.getString(KEY_PIN_HASH, null)
        if (saltB64.isNullOrEmpty() || hashB64.isNullOrEmpty()) {
            return PinCheckResult.NotConfigured
        }

        val lockoutSeconds = remainingPinLockoutSeconds()
        if (lockoutSeconds > 0L) {
            return PinCheckResult.LockedOut(lockoutSeconds)
        }

        val salt = Base64.decode(saltB64, Base64.NO_WRAP)
        val expectedHash = Base64.decode(hashB64, Base64.NO_WRAP)
        val candidateHash = pbkdf2(candidatePin.toCharArray(), salt, PIN_ITERATIONS)
        val matches = MessageDigest.isEqual(expectedHash, candidateHash)
        candidateHash.fill(0)
        expectedHash.fill(0)

        if (matches) {
            prefs.edit()
                .putInt(KEY_FAILED_ATTEMPTS, 0)
                .putLong(KEY_LOCKOUT_UNTIL_ELAPSED, 0L)
                .putLong(KEY_LOCKOUT_UNTIL_EPOCH, 0L)
                .apply()
            return PinCheckResult.Verified
        }

        val newAttempts = prefs.getInt(KEY_FAILED_ATTEMPTS, 0) + 1
        val cooldownSec = when {
            newAttempts >= 10 -> 300L
            newAttempts >= 8 -> 120L
            newAttempts >= 5 -> 30L
            else -> 0L
        }
        val editor = prefs.edit().putInt(KEY_FAILED_ATTEMPTS, newAttempts)
        if (cooldownSec > 0L) {
            val nowElapsed = elapsedRealtimeProvider()
            val nowEpoch = epochTimeProvider()
            editor.putLong(KEY_LOCKOUT_UNTIL_ELAPSED, nowElapsed + cooldownSec * 1000L)
            editor.putLong(KEY_LOCKOUT_UNTIL_EPOCH, nowEpoch + cooldownSec * 1000L)
            editor.apply()
            return PinCheckResult.LockedOut(cooldownSec)
        }
        editor.apply()
        val remainingBeforeNextLock = (5 - newAttempts).coerceAtLeast(1)
        return PinCheckResult.Invalid(remainingBeforeNextLock)
    }

    fun isHardwareKeystoreAvailable(): Boolean {
        if (!useKeystoreEncryption) return false
        return try {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE)
            ks.load(null)
            ks.containsAlias(KEYSTORE_ALIAS) || getOrCreateMasterKey() != null
        } catch (_: Exception) {
            false
        }
    }

    private fun wrapBytes(plain: ByteArray): String {
        if (!useKeystoreEncryption) {
            return "RAW:" + Base64.encodeToString(plain, Base64.NO_WRAP)
        }
        val key = getOrCreateMasterKey()
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plain)
        return Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(ciphertext, Base64.NO_WRAP)
    }

    private fun unwrapBytes(wrapped: String): ByteArray {
        if (!useKeystoreEncryption && wrapped.startsWith("RAW:")) {
            return Base64.decode(wrapped.removePrefix("RAW:"), Base64.NO_WRAP)
        }
        val parts = wrapped.split(":")
        require(parts.size == 2) { "Corrupted wrapped key material" }
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
        val key = getOrCreateMasterKey()
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    private fun getOrCreateMasterKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEYSTORE_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        val specBuilder = KeyGenParameterSpec.Builder(
            KEYSTORE_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // Keep compatible across devices with or without StrongBox
            specBuilder.setUnlockedDeviceRequired(false)
        }

        keyGenerator.init(specBuilder.build())
        return keyGenerator.generateKey()
    }

    private fun pbkdf2(password: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            password.fill('\u0000')
        }
    }

    companion object {
        private const val PREFS_NAME = "scrollguard_vault_prefs"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "scrollguard_db_wrap_v1"
        private const val AES_GCM = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val SALT_BYTES = 16
        private const val PIN_ITERATIONS = 120_000

        private const val KEY_ONBOARDING_DONE = "onboarding_done"
        private const val KEY_PIN_SALT = "pin_salt"
        private const val KEY_PIN_HASH = "pin_hash"
        private const val KEY_FAILED_ATTEMPTS = "failed_pin_attempts"
        private const val KEY_LOCKOUT_UNTIL_ELAPSED = "pin_lockout_until_elapsed"
        private const val KEY_LOCKOUT_UNTIL_EPOCH = "pin_lockout_until_epoch"
        private const val KEY_BIOMETRIC_ENABLED = "biometric_enabled"
        private const val KEY_SETTINGS_LOCK_ENABLED = "settings_lock_enabled"
        private const val KEY_WRAPPED_DB_KEY = "wrapped_db_key"

        fun isValidPinFormat(pin: String): Boolean =
            pin.length in 4..8 && pin.all { it.isDigit() }
    }
}
