package com.example.ui.auth

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

data class AquaAuthAuditEntry(
    val timestampMs: Long,
    val action: String,
    val detail: String
)

sealed interface PasscodeVerifyResult {
    data object Success : PasscodeVerifyResult
    data class Invalid(val remainingAttempts: Int) : PasscodeVerifyResult
    data class LockedOut(val retryAfterSeconds: Int) : PasscodeVerifyResult
    data object NotConfigured : PasscodeVerifyResult
}

data class AquaAuthUiState(
    val aquaId: String = "",
    val appLockEnabled: Boolean = false,
    val biometricEnabled: Boolean = false,
    val sessionLocked: Boolean = false,
    val lastAuthMethod: String = "Google + Firebase Auth",
    val auditEntries: List<AquaAuthAuditEntry> = emptyList()
)

/**
 * Manages Aqua AI's per-account local security identity, Aqua ID derivation,
 * salted PBKDF2-HMAC-SHA256 App Lock passcode, biometric gate preference,
 * failed-attempt cooldown protection, and real auth event history.
 */
class AquaAccountLockManager(context: Context) {
    private val appContext = context.applicationContext ?: context
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val secureRandom = SecureRandom()

    fun isAppLockEnabled(uid: String): Boolean {
        if (uid.isBlank()) return false
        return !prefs.getString(passcodeKey(uid), null).isNullOrBlank()
    }

    fun isBiometricEnabled(uid: String): Boolean {
        if (uid.isBlank() || !isAppLockEnabled(uid)) return false
        return prefs.getBoolean(biometricKey(uid), false)
    }

    fun setBiometricEnabled(uid: String, enabled: Boolean) {
        if (uid.isBlank() || !isAppLockEnabled(uid)) return
        prefs.edit().putBoolean(biometricKey(uid), enabled).apply()
        recordAuthEvent(
            uid = uid,
            action = if (enabled) "Biometric Lock Enabled" else "Biometric Lock Disabled",
            detail = "On-device BiometricPrompt app lock updated"
        )
        refreshSharedState(uid)
    }

    fun isValidPasscodeFormat(passcode: String): Boolean =
        passcode.length == PASSCODE_LENGTH && passcode.all { it.isDigit() }

    fun setPasscode(uid: String, passcode: String): Boolean {
        if (uid.isBlank() || !isValidPasscodeFormat(passcode)) return false
        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val hash = pbkdf2Hash(passcode.toCharArray(), salt)
        val encoded = "${Base64.encodeToString(salt, Base64.NO_WRAP)}:${Base64.encodeToString(hash, Base64.NO_WRAP)}"
        prefs.edit()
            .putString(passcodeKey(uid), encoded)
            .remove(failedCountKey(uid))
            .remove(cooldownUntilKey(uid))
            .apply()
        unlockedUids.update { it + uid }
        recordAuthEvent(
            uid = uid,
            action = "Aqua Passcode Configured",
            detail = "PBKDF2-HMAC-SHA256 6-digit App Lock enabled"
        )
        refreshSharedState(uid)
        return true
    }

    fun disablePasscode(uid: String) {
        if (uid.isBlank()) return
        prefs.edit()
            .remove(passcodeKey(uid))
            .remove(biometricKey(uid))
            .remove(failedCountKey(uid))
            .remove(cooldownUntilKey(uid))
            .apply()
        unlockedUids.update { it + uid }
        recordAuthEvent(
            uid = uid,
            action = "Aqua App Lock Disabled",
            detail = "Passcode & biometric lock cleared"
        )
        refreshSharedState(uid)
    }

    fun verifyPasscode(uid: String, candidate: String, nowMs: Long = System.currentTimeMillis()): PasscodeVerifyResult {
        if (uid.isBlank()) return PasscodeVerifyResult.NotConfigured
        val stored = prefs.getString(passcodeKey(uid), null) ?: return PasscodeVerifyResult.NotConfigured

        val cooldownUntil = prefs.getLong(cooldownUntilKey(uid), 0L)
        if (nowMs < cooldownUntil) {
            val remainingSec = (((cooldownUntil - nowMs) + 999L) / 1000L).toInt().coerceAtLeast(1)
            return PasscodeVerifyResult.LockedOut(remainingSec)
        }

        val parts = stored.split(":")
        if (parts.size != 2) return PasscodeVerifyResult.NotConfigured
        val salt = runCatching { Base64.decode(parts[0], Base64.NO_WRAP) }.getOrNull()
            ?: return PasscodeVerifyResult.NotConfigured
        val expectedHash = runCatching { Base64.decode(parts[1], Base64.NO_WRAP) }.getOrNull()
            ?: return PasscodeVerifyResult.NotConfigured

        if (!isValidPasscodeFormat(candidate)) {
            return recordFailure(uid, nowMs)
        }

        val candidateHash = pbkdf2Hash(candidate.toCharArray(), salt)
        return if (MessageDigest.isEqual(candidateHash, expectedHash)) {
            prefs.edit()
                .remove(failedCountKey(uid))
                .remove(cooldownUntilKey(uid))
                .apply()
            unlockSession(uid, method = "Aqua Passcode")
            PasscodeVerifyResult.Success
        } else {
            recordFailure(uid, nowMs)
        }
    }

    private fun recordFailure(uid: String, nowMs: Long): PasscodeVerifyResult {
        val nextFails = prefs.getInt(failedCountKey(uid), 0) + 1
        if (nextFails >= MAX_FAILED_ATTEMPTS) {
            val until = nowMs + COOLDOWN_MS
            prefs.edit()
                .putInt(failedCountKey(uid), 0)
                .putLong(cooldownUntilKey(uid), until)
                .apply()
            recordAuthEvent(
                uid = uid,
                action = "Passcode Cooldown Triggered",
                detail = "5 failed unlock attempts; 30s cooldown active"
            )
            refreshSharedState(uid)
            return PasscodeVerifyResult.LockedOut((COOLDOWN_MS / 1000L).toInt())
        }
        prefs.edit().putInt(failedCountKey(uid), nextFails).apply()
        return PasscodeVerifyResult.Invalid(MAX_FAILED_ATTEMPTS - nextFails)
    }

    fun syncSessionOnLaunch(uid: String) {
        if (uid.isBlank()) return
        refreshSharedState(uid)
    }

    fun markFreshSignInUnlocked(uid: String, method: String = "Google Credential Manager") {
        if (uid.isBlank()) return
        unlockedUids.update { it + uid }
        prefs.edit().putString(lastMethodKey(uid), method).apply()
        recordAuthEvent(
            uid = uid,
            action = "Authenticated Session Started",
            detail = method
        )
        refreshSharedState(uid)
    }

    fun lockSession(uid: String) {
        if (uid.isBlank() || !isAppLockEnabled(uid)) return
        unlockedUids.update { it - uid }
        recordAuthEvent(
            uid = uid,
            action = "Aqua Session Locked",
            detail = "Manual app lock activated"
        )
        refreshSharedState(uid)
    }

    fun unlockSession(uid: String, method: String = "Biometric Verification") {
        if (uid.isBlank()) return
        unlockedUids.update { it + uid }
        prefs.edit().putString(lastMethodKey(uid), method).apply()
        recordAuthEvent(
            uid = uid,
            action = "Aqua Session Unlocked",
            detail = method
        )
        refreshSharedState(uid)
    }

    fun clearRuntimeSession(uid: String? = null) {
        if (uid.isNullOrBlank()) {
            unlockedUids.value = emptySet()
            sharedState.value = AquaAuthUiState()
        } else {
            recordAuthEvent(
                uid = uid,
                action = "Signed Out",
                detail = "Cleared Firebase Auth & Credential Manager session"
            )
            unlockedUids.update { it - uid }
            sharedState.value = AquaAuthUiState()
        }
    }

    fun isSessionCurrentlyLocked(uid: String): Boolean {
        if (uid.isBlank()) return false
        return isAppLockEnabled(uid) && uid !in unlockedUids.value
    }

    fun snapshotState(uid: String): AquaAuthUiState {
        if (uid.isBlank()) return AquaAuthUiState()
        val enabled = isAppLockEnabled(uid)
        val locked = enabled && uid !in unlockedUids.value
        return AquaAuthUiState(
            aquaId = deriveAquaId(uid),
            appLockEnabled = enabled,
            biometricEnabled = isBiometricEnabled(uid),
            sessionLocked = locked,
            lastAuthMethod = prefs.getString(lastMethodKey(uid), null) ?: "Google + Firebase Auth",
            auditEntries = getAuthAuditLog(uid)
        )
    }

    fun refreshSharedState(uid: String) {
        sharedState.value = snapshotState(uid)
    }

    fun recordAuthEvent(uid: String, action: String, detail: String, timestampMs: Long = System.currentTimeMillis()) {
        if (uid.isBlank()) return
        val existing = getAuthAuditLog(uid).toMutableList()
        existing.add(0, AquaAuthAuditEntry(timestampMs = timestampMs, action = action, detail = detail))
        val trimmed = existing.take(MAX_AUDIT_ENTRIES)
        val arr = JSONArray()
        trimmed.forEach { entry ->
            arr.put(
                JSONObject().apply {
                    put("ts", entry.timestampMs)
                    put("action", entry.action)
                    put("detail", entry.detail)
                }
            )
        }
        prefs.edit().putString(auditLogKey(uid), arr.toString()).apply()
    }

    fun getAuthAuditLog(uid: String): List<AquaAuthAuditEntry> {
        if (uid.isBlank()) return emptyList()
        val raw = prefs.getString(auditLogKey(uid), null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val ts = obj.optLong("ts", 0L)
                    val action = obj.optString("action", "")
                    if (ts <= 0L || action.isBlank()) continue
                    add(
                        AquaAuthAuditEntry(
                            timestampMs = ts,
                            action = action,
                            detail = obj.optString("detail", "")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun pbkdf2Hash(passcode: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(passcode, salt, PBKDF2_ITERATIONS, HASH_BITS)
        return try {
            SecretKeyFactory.getInstance(PBKDF2_ALGO).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun passcodeKey(uid: String) = "pin_hash_$uid"
    private fun biometricKey(uid: String) = "pin_bio_$uid"
    private fun failedCountKey(uid: String) = "pin_fails_$uid"
    private fun cooldownUntilKey(uid: String) = "pin_cooldown_$uid"
    private fun lastMethodKey(uid: String) = "last_method_$uid"
    private fun auditLogKey(uid: String) = "auth_audit_$uid"

    companion object {
        private const val PREFS_NAME = "aqua_auth_lock_prefs"
        private const val PBKDF2_ALGO = "PBKDF2WithHmacSHA256"
        private const val PBKDF2_ITERATIONS = 65_536
        private const val HASH_BITS = 256
        private const val SALT_BYTES = 16
        private const val PASSCODE_LENGTH = 6
        private const val MAX_FAILED_ATTEMPTS = 5
        private const val COOLDOWN_MS = 30_000L
        private const val MAX_AUDIT_ENTRIES = 12

        private val unlockedUids = MutableStateFlow<Set<String>>(emptySet())
        private val sharedState = MutableStateFlow(AquaAuthUiState())

        val authUiState: StateFlow<AquaAuthUiState> = sharedState.asStateFlow()

        fun deriveAquaId(uid: String): String {
            val trimmed = uid.trim()
            if (trimmed.isEmpty()) return "AQUA-UNVERIFIED"
            val digest = MessageDigest.getInstance("SHA-256").digest(trimmed.toByteArray(Charsets.UTF_8))
            val hex = digest.joinToString("") { "%02X".format(it) }
            return "AQUA-${hex.substring(0, 4)}-${hex.substring(4, 8)}"
        }
    }
}
