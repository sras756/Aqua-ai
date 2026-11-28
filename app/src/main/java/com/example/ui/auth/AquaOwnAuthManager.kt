package com.example.ui.auth

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.core.security.AquaDatabaseKeyManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class AquaOwnAccountSummary(
    val uid: String,
    val aquaId: String,
    val identifier: String,
    val email: String,
    val displayName: String,
    val biometricEnabled: Boolean,
    val createdAtMs: Long,
    val lastSignInAtMs: Long
)

sealed interface AquaRegisterResult {
    data class Success(
        val account: AquaOwnAccountSummary,
        val oneTimeRecoveryKey: String
    ) : AquaRegisterResult

    data class Error(val message: String) : AquaRegisterResult
}

sealed interface AquaSignInResult {
    data class Success(val account: AquaOwnAccountSummary) : AquaSignInResult
    data class InvalidCredentials(val remainingAttempts: Int) : AquaSignInResult
    data class LockedOut(val retryAfterSeconds: Int) : AquaSignInResult
    data class Error(val message: String) : AquaSignInResult
}

sealed interface AquaRecoveryResult {
    data class Success(
        val account: AquaOwnAccountSummary,
        val newRecoveryKey: String
    ) : AquaRecoveryResult

    data class Invalid(val remainingAttempts: Int) : AquaRecoveryResult
    data class LockedOut(val retryAfterSeconds: Int) : AquaRecoveryResult
    data class Error(val message: String) : AquaRecoveryResult
}

/**
 * First-party Aqua AI account & authentication manager.
 * - Zero fake or pre-seeded accounts.
 * - Salted PBKDF2-HMAC-SHA256 (65,536 iterations) for passwords & one-time recovery keys.
 * - Constant-time digest comparison via MessageDigest.isEqual.
 * - 5-attempt / 30s brute-force lockout protection per account.
 * - Android Keystore AES-256-GCM encrypted credential store.
 */
class AquaOwnAuthManager(context: Context) {
    private val appContext = context.applicationContext ?: context
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lockManager = AquaAccountLockManager(appContext)
    private val secureRandom = SecureRandom()

    private data class StoredAccountRecord(
        val uid: String,
        val aquaId: String,
        val identifier: String,
        val email: String,
        val displayName: String,
        val passwordSaltB64: String,
        val passwordHashB64: String,
        val recoverySaltB64: String,
        val recoveryHashB64: String,
        val biometricEnabled: Boolean,
        val failedAttempts: Int,
        val cooldownUntilMs: Long,
        val createdAtMs: Long,
        val lastSignInAtMs: Long
    ) {
        fun toSummary(): AquaOwnAccountSummary = AquaOwnAccountSummary(
            uid = uid,
            aquaId = aquaId,
            identifier = identifier,
            email = email,
            displayName = displayName,
            biometricEnabled = biometricEnabled,
            createdAtMs = createdAtMs,
            lastSignInAtMs = lastSignInAtMs
        )

        fun toJson(): JSONObject = JSONObject().apply {
            put("uid", uid)
            put("aquaId", aquaId)
            put("identifier", identifier)
            put("email", email)
            put("displayName", displayName)
            put("passwordSaltB64", passwordSaltB64)
            put("passwordHashB64", passwordHashB64)
            put("recoverySaltB64", recoverySaltB64)
            put("recoveryHashB64", recoveryHashB64)
            put("biometricEnabled", biometricEnabled)
            put("failedAttempts", failedAttempts)
            put("cooldownUntilMs", cooldownUntilMs)
            put("createdAtMs", createdAtMs)
            put("lastSignInAtMs", lastSignInAtMs)
        }

        companion object {
            fun fromJson(obj: JSONObject): StoredAccountRecord? {
                val uid = obj.optString("uid", "").trim()
                val identifier = obj.optString("identifier", "").trim()
                val email = obj.optString("email", "").trim()
                val pwSalt = obj.optString("passwordSaltB64", "")
                val pwHash = obj.optString("passwordHashB64", "")
                val recSalt = obj.optString("recoverySaltB64", "")
                val recHash = obj.optString("recoveryHashB64", "")
                if (uid.isBlank() || identifier.isBlank() || email.isBlank() ||
                    pwSalt.isBlank() || pwHash.isBlank() || recSalt.isBlank() || recHash.isBlank()
                ) {
                    return null
                }
                return StoredAccountRecord(
                    uid = uid,
                    aquaId = obj.optString("aquaId", AquaAccountLockManager.deriveAquaId(uid)),
                    identifier = identifier,
                    email = email,
                    displayName = obj.optString("displayName", identifier).ifBlank { identifier },
                    passwordSaltB64 = pwSalt,
                    passwordHashB64 = pwHash,
                    recoverySaltB64 = recSalt,
                    recoveryHashB64 = recHash,
                    biometricEnabled = obj.optBoolean("biometricEnabled", false),
                    failedAttempts = obj.optInt("failedAttempts", 0).coerceAtLeast(0),
                    cooldownUntilMs = obj.optLong("cooldownUntilMs", 0L).coerceAtLeast(0L),
                    createdAtMs = obj.optLong("createdAtMs", 0L),
                    lastSignInAtMs = obj.optLong("lastSignInAtMs", 0L)
                )
            }
        }
    }

    private data class RegistrySnapshot(
        val activeUid: String?,
        val accounts: MutableList<StoredAccountRecord>
    )

    fun syncFromSavedState(): AquaOwnAccountSummary? {
        synchronized(REGISTRY_LOCK) {
            val snap = loadRegistry()
            publishFlows(snap)
            return snap.activeUid?.let { uid -> snap.accounts.firstOrNull { it.uid == uid }?.toSummary() }
        }
    }

    fun getActiveAccount(): AquaOwnAccountSummary? {
        synchronized(REGISTRY_LOCK) {
            val snap = loadRegistry()
            val uid = snap.activeUid ?: return null
            return snap.accounts.firstOrNull { it.uid == uid }?.toSummary()
        }
    }

    fun listAccounts(): List<AquaOwnAccountSummary> {
        synchronized(REGISTRY_LOCK) {
            return loadRegistry().accounts.map { it.toSummary() }
        }
    }

    fun registerAccount(
        rawIdentifier: String,
        rawDisplayName: String,
        password: String,
        enableBiometric: Boolean = false,
        activateImmediately: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): AquaRegisterResult {
        val identifier = normalizeIdentifier(rawIdentifier)
            ?: return AquaRegisterResult.Error("Enter a valid email address or @handle (e.g. alex@domain.com or @alex_99).")
        val displayName = sanitizeDisplayName(rawDisplayName)
            ?: return AquaRegisterResult.Error("Display name must be between 2 and 40 characters.")
        val pwError = validatePasswordStrength(password)
        if (pwError != null) return AquaRegisterResult.Error(pwError)

        val email = deriveEmail(identifier)
        val uid = deriveOwnUid(identifier)
        val aquaId = AquaAccountLockManager.deriveAquaId(uid)

        synchronized(REGISTRY_LOCK) {
            val snap = loadRegistry()
            if (snap.accounts.any { it.uid == uid || it.identifier == identifier || it.email == email }) {
                return AquaRegisterResult.Error("An Aqua AI account already exists for $identifier. Sign in or recover your password.")
            }

            val pwSalt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
            val pwHash = pbkdf2Hash(password.toCharArray(), pwSalt)

            val rawRecoveryKey = generateRecoveryKey()
            val normalizedRecovery = normalizeRecoveryKey(rawRecoveryKey)
            val recSalt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
            val recHash = pbkdf2Hash(normalizedRecovery.toCharArray(), recSalt)

            val record = StoredAccountRecord(
                uid = uid,
                aquaId = aquaId,
                identifier = identifier,
                email = email,
                displayName = displayName,
                passwordSaltB64 = Base64.encodeToString(pwSalt, Base64.NO_WRAP),
                passwordHashB64 = Base64.encodeToString(pwHash, Base64.NO_WRAP),
                recoverySaltB64 = Base64.encodeToString(recSalt, Base64.NO_WRAP),
                recoveryHashB64 = Base64.encodeToString(recHash, Base64.NO_WRAP),
                biometricEnabled = enableBiometric,
                failedAttempts = 0,
                cooldownUntilMs = 0L,
                createdAtMs = nowMs,
                lastSignInAtMs = if (activateImmediately) nowMs else 0L
            )

            snap.accounts.add(0, record)
            val updatedSnap = if (activateImmediately) {
                snap.copy(activeUid = uid)
            } else {
                snap
            }
            saveRegistry(updatedSnap)
            lockManager.recordAuthEvent(
                uid = uid,
                action = "Aqua Account Created",
                detail = "PBKDF2-HMAC-SHA256 identity $aquaId ($identifier)",
                timestampMs = nowMs
            )
            if (activateImmediately) {
                lockManager.markFreshSignInUnlocked(uid, "Aqua Own Account Registration")
            }
            publishFlows(updatedSnap)
            return AquaRegisterResult.Success(
                account = record.toSummary(),
                oneTimeRecoveryKey = rawRecoveryKey
            )
        }
    }

    fun activateRegisteredSession(uid: String, nowMs: Long = System.currentTimeMillis()): AquaOwnAccountSummary? {
        synchronized(REGISTRY_LOCK) {
            val snap = loadRegistry()
            val idx = snap.accounts.indexOfFirst { it.uid == uid }
            if (idx < 0) return null
            val updated = snap.accounts[idx].copy(lastSignInAtMs = nowMs)
            snap.accounts[idx] = updated
            val nextSnap = snap.copy(activeUid = updated.uid)
            saveRegistry(nextSnap)
            lockManager.markFreshSignInUnlocked(updated.uid, "Aqua Own Account")
            publishFlows(nextSnap)
            return updated.toSummary()
        }
    }

    fun signInWithPassword(
        rawIdentifier: String,
        password: String,
        nowMs: Long = System.currentTimeMillis()
    ): AquaSignInResult {
        val identifier = rawIdentifier.trim().lowercase()
        if (identifier.isBlank()) {
            return AquaSignInResult.Error("Enter your Aqua AI email or @handle.")
        }
        if (password.isEmpty()) {
            return AquaSignInResult.Error("Enter your password.")
        }

        synchronized(REGISTRY_LOCK) {
            val snap = loadRegistry()
            val idx = snap.accounts.indexOfFirst {
                it.identifier == identifier || it.email == identifier
            }
            if (idx < 0) {
                return AquaSignInResult.Error("No Aqua AI account found for '$identifier'.")
            }

            val record = snap.accounts[idx]
            if (nowMs < record.cooldownUntilMs) {
                val waitSec = (((record.cooldownUntilMs - nowMs) + 999L) / 1000L).toInt().coerceAtLeast(1)
                return AquaSignInResult.LockedOut(waitSec)
            }

            val salt = runCatching { Base64.decode(record.passwordSaltB64, Base64.NO_WRAP) }.getOrNull()
            val expectedHash = runCatching { Base64.decode(record.passwordHashB64, Base64.NO_WRAP) }.getOrNull()
            if (salt == null || expectedHash == null) {
                return AquaSignInResult.Error("Stored credential envelope is corrupted. Reset via Recovery Key.")
            }

            val candidateHash = pbkdf2Hash(password.toCharArray(), salt)
            return if (MessageDigest.isEqual(candidateHash, expectedHash)) {
                val updated = record.copy(
                    failedAttempts = 0,
                    cooldownUntilMs = 0L,
                    lastSignInAtMs = nowMs
                )
                snap.accounts[idx] = updated
                val nextSnap = snap.copy(activeUid = updated.uid)
                saveRegistry(nextSnap)
                lockManager.markFreshSignInUnlocked(updated.uid, "Aqua Own Account Password")
                publishFlows(nextSnap)
                AquaSignInResult.Success(updated.toSummary())
            } else {
                val nextFails = record.failedAttempts + 1
                if (nextFails >= MAX_FAILED_ATTEMPTS) {
                    val cooldownUntil = nowMs + COOLDOWN_MS
                    snap.accounts[idx] = record.copy(failedAttempts = 0, cooldownUntilMs = cooldownUntil)
                    saveRegistry(snap)
                    lockManager.recordAuthEvent(
                        uid = record.uid,
                        action = "Aqua Sign-In Cooldown",
                        detail = "5 failed password attempts; 30s lockout active",
                        timestampMs = nowMs
                    )
                    AquaSignInResult.LockedOut((COOLDOWN_MS / 1000L).toInt())
                } else {
                    snap.accounts[idx] = record.copy(failedAttempts = nextFails)
                    saveRegistry(snap)
                    AquaSignInResult.InvalidCredentials(MAX_FAILED_ATTEMPTS - nextFails)
                }
            }
        }
    }

    fun signInWithBiometricVerified(
        uid: String,
        nowMs: Long = System.currentTimeMillis()
    ): AquaSignInResult {
        synchronized(REGISTRY_LOCK) {
            val snap = loadRegistry()
            val idx = snap.accounts.indexOfFirst { it.uid == uid }
            if (idx < 0) return AquaSignInResult.Error("Saved Aqua AI account not found.")
            val record = snap.accounts[idx]
            if (!record.biometricEnabled) {
                return AquaSignInResult.Error("Biometric Quick Sign-In is not enabled for this account.")
            }
            if (nowMs < record.cooldownUntilMs) {
                val waitSec = (((record.cooldownUntilMs - nowMs) + 999L) / 1000L).toInt().coerceAtLeast(1)
                return AquaSignInResult.LockedOut(waitSec)
            }
            val updated = record.copy(failedAttempts = 0, cooldownUntilMs = 0L, lastSignInAtMs = nowMs)
            snap.accounts[idx] = updated
            val nextSnap = snap.copy(activeUid = updated.uid)
            saveRegistry(nextSnap)
            lockManager.markFreshSignInUnlocked(updated.uid, "Aqua Biometric Sign-In")
            publishFlows(nextSnap)
            return AquaSignInResult.Success(updated.toSummary())
        }
    }

    fun resetPasswordWithRecoveryKey(
        rawIdentifier: String,
        rawRecoveryKey: String,
        newPassword: String,
        activateImmediately: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): AquaRecoveryResult {
        val identifier = rawIdentifier.trim().lowercase()
        if (identifier.isBlank()) {
            return AquaRecoveryResult.Error("Enter your Aqua AI email or @handle.")
        }
        val normalizedKey = normalizeRecoveryKey(rawRecoveryKey)
        if (normalizedKey.length < 12) {
            return AquaRecoveryResult.Error("Enter your full AQUA recovery key.")
        }
        val pwError = validatePasswordStrength(newPassword)
        if (pwError != null) return AquaRecoveryResult.Error(pwError)

        synchronized(REGISTRY_LOCK) {
            val snap = loadRegistry()
            val idx = snap.accounts.indexOfFirst {
                it.identifier == identifier || it.email == identifier
            }
            if (idx < 0) {
                return AquaRecoveryResult.Error("No Aqua AI account found for '$identifier'.")
            }

            val record = snap.accounts[idx]
            if (nowMs < record.cooldownUntilMs) {
                val waitSec = (((record.cooldownUntilMs - nowMs) + 999L) / 1000L).toInt().coerceAtLeast(1)
                return AquaRecoveryResult.LockedOut(waitSec)
            }

            val recSalt = runCatching { Base64.decode(record.recoverySaltB64, Base64.NO_WRAP) }.getOrNull()
            val expectedRecHash = runCatching { Base64.decode(record.recoveryHashB64, Base64.NO_WRAP) }.getOrNull()
            if (recSalt == null || expectedRecHash == null) {
                return AquaRecoveryResult.Error("Recovery verifier unavailable for this account.")
            }

            val candidateHash = pbkdf2Hash(normalizedKey.toCharArray(), recSalt)
            if (!MessageDigest.isEqual(candidateHash, expectedRecHash)) {
                val nextFails = record.failedAttempts + 1
                return if (nextFails >= MAX_FAILED_ATTEMPTS) {
                    val cooldownUntil = nowMs + COOLDOWN_MS
                    snap.accounts[idx] = record.copy(failedAttempts = 0, cooldownUntilMs = cooldownUntil)
                    saveRegistry(snap)
                    AquaRecoveryResult.LockedOut((COOLDOWN_MS / 1000L).toInt())
                } else {
                    snap.accounts[idx] = record.copy(failedAttempts = nextFails)
                    saveRegistry(snap)
                    AquaRecoveryResult.Invalid(MAX_FAILED_ATTEMPTS - nextFails)
                }
            }

            val newPwSalt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
            val newPwHash = pbkdf2Hash(newPassword.toCharArray(), newPwSalt)
            val rotatedRecoveryKey = generateRecoveryKey()
            val newRecSalt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
            val newRecHash = pbkdf2Hash(normalizeRecoveryKey(rotatedRecoveryKey).toCharArray(), newRecSalt)

            val updated = record.copy(
                passwordSaltB64 = Base64.encodeToString(newPwSalt, Base64.NO_WRAP),
                passwordHashB64 = Base64.encodeToString(newPwHash, Base64.NO_WRAP),
                recoverySaltB64 = Base64.encodeToString(newRecSalt, Base64.NO_WRAP),
                recoveryHashB64 = Base64.encodeToString(newRecHash, Base64.NO_WRAP),
                failedAttempts = 0,
                cooldownUntilMs = 0L,
                lastSignInAtMs = if (activateImmediately) nowMs else record.lastSignInAtMs
            )
            snap.accounts[idx] = updated
            val nextSnap = if (activateImmediately) snap.copy(activeUid = updated.uid) else snap
            saveRegistry(nextSnap)
            lockManager.recordAuthEvent(
                uid = updated.uid,
                action = "Password Reset via Recovery Key",
                detail = "Password updated & one-time recovery key rotated",
                timestampMs = nowMs
            )
            if (activateImmediately) {
                lockManager.markFreshSignInUnlocked(updated.uid, "Aqua Account Recovery")
            }
            publishFlows(nextSnap)
            return AquaRecoveryResult.Success(updated.toSummary(), rotatedRecoveryKey)
        }
    }

    fun changePassword(uid: String, currentPassword: String, newPassword: String): Result<Unit> = runCatching {
        val pwError = validatePasswordStrength(newPassword)
        require(pwError == null) { pwError ?: "Invalid password" }
        synchronized(REGISTRY_LOCK) {
            val snap = loadRegistry()
            val idx = snap.accounts.indexOfFirst { it.uid == uid }
            require(idx >= 0) { "Aqua account not found." }
            val record = snap.accounts[idx]
            val curSalt = Base64.decode(record.passwordSaltB64, Base64.NO_WRAP)
            val curExpected = Base64.decode(record.passwordHashB64, Base64.NO_WRAP)
            val curCandidate = pbkdf2Hash(currentPassword.toCharArray(), curSalt)
            require(MessageDigest.isEqual(curCandidate, curExpected)) { "Current password is incorrect." }

            val newSalt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
            val newHash = pbkdf2Hash(newPassword.toCharArray(), newSalt)
            snap.accounts[idx] = record.copy(
                passwordSaltB64 = Base64.encodeToString(newSalt, Base64.NO_WRAP),
                passwordHashB64 = Base64.encodeToString(newHash, Base64.NO_WRAP)
            )
            saveRegistry(snap)
            lockManager.recordAuthEvent(
                uid = uid,
                action = "Aqua Password Changed",
                detail = "PBKDF2-HMAC-SHA256 credential rotated"
            )
            publishFlows(snap)
        }
    }

    fun setBiometricQuickSignIn(uid: String, enabled: Boolean) {
        synchronized(REGISTRY_LOCK) {
            val snap = loadRegistry()
            val idx = snap.accounts.indexOfFirst { it.uid == uid }
            if (idx < 0) return
            snap.accounts[idx] = snap.accounts[idx].copy(biometricEnabled = enabled)
            saveRegistry(snap)
            lockManager.recordAuthEvent(
                uid = uid,
                action = if (enabled) "Biometric Sign-In Enabled" else "Biometric Sign-In Disabled",
                detail = "Aqua Own Auth quick unlock updated"
            )
            publishFlows(snap)
        }
    }

    fun signOut() {
        synchronized(REGISTRY_LOCK) {
            val snap = loadRegistry()
            val prevUid = snap.activeUid
            if (prevUid != null) {
                lockManager.clearRuntimeSession(prevUid)
            }
            val nextSnap = snap.copy(activeUid = null)
            saveRegistry(nextSnap)
            publishFlows(nextSnap)
        }
    }

    fun clearAllForTesting() {
        synchronized(REGISTRY_LOCK) {
            prefs.edit().remove(KEY_ENCRYPTED_REGISTRY).commit()
            _activeAccountFlow.value = null
            _accountsFlow.value = emptyList()
        }
    }

    private fun publishFlows(snap: RegistrySnapshot) {
        val list = snap.accounts.map { it.toSummary() }
        _accountsFlow.value = list
        _activeAccountFlow.value = snap.activeUid?.let { uid -> list.firstOrNull { it.uid == uid } }
    }

    private fun loadRegistry(): RegistrySnapshot {
        val raw = decryptRegistryJson() ?: return RegistrySnapshot(null, mutableListOf())
        return runCatching {
            val root = JSONObject(raw)
            val activeUid = root.optString("activeUid", "").takeIf { it.isNotBlank() }
            val arr = root.optJSONArray("accounts") ?: JSONArray()
            val list = mutableListOf<StoredAccountRecord>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                StoredAccountRecord.fromJson(obj)?.let { list.add(it) }
            }
            RegistrySnapshot(activeUid, list)
        }.getOrDefault(RegistrySnapshot(null, mutableListOf()))
    }

    private fun saveRegistry(snap: RegistrySnapshot) {
        val root = JSONObject().apply {
            put("activeUid", snap.activeUid.orEmpty())
            val arr = JSONArray()
            snap.accounts.forEach { arr.put(it.toJson()) }
            put("accounts", arr)
        }
        val encrypted = encryptRegistryJson(root.toString())
        prefs.edit().putString(KEY_ENCRYPTED_REGISTRY, encrypted).commit()
    }

    private fun encryptRegistryJson(plainJson: String): String {
        val key = getOrCreateMasterKey()
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plainJson.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(1 + iv.size + ciphertext.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(ciphertext, 0, combined, 1 + iv.size, ciphertext.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decryptRegistryJson(): String? {
        val encoded = prefs.getString(KEY_ENCRYPTED_REGISTRY, null) ?: return null
        return runCatching {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            val ivLen = combined[0].toInt() and 0xFF
            val iv = combined.copyOfRange(1, 1 + ivLen)
            val ciphertext = combined.copyOfRange(1 + ivLen, combined.size)
            val cipher = Cipher.getInstance(AES_GCM)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateMasterKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrNull()
    }

    private fun getOrCreateMasterKey(): SecretKey {
        val ksResult = runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey
            if (existing != null) return@runCatching existing
            val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            val spec = KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            gen.init(spec)
            gen.generateKey()
        }
        if (ksResult.isSuccess) return ksResult.getOrThrow()

        if (!AquaDatabaseKeyManager.isRobolectricEnvironment()) {
            throw SecurityException("AndroidKeyStore unavailable for Aqua Auth vault.", ksResult.exceptionOrNull())
        }
        val existingFallback = prefs.getString(KEY_JVM_TEST_AES_KEY, null)
        if (existingFallback != null) {
            return SecretKeySpec(Base64.decode(existingFallback, Base64.NO_WRAP), "AES")
        }
        val raw = ByteArray(32).also { secureRandom.nextBytes(it) }
        prefs.edit().putString(KEY_JVM_TEST_AES_KEY, Base64.encodeToString(raw, Base64.NO_WRAP)).commit()
        return SecretKeySpec(raw, "AES")
    }

    private fun pbkdf2Hash(secretChars: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(secretChars, salt, PBKDF2_ITERATIONS, HASH_BITS)
        return try {
            SecretKeyFactory.getInstance(PBKDF2_ALGO).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun generateRecoveryKey(): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val chars = CharArray(12) { alphabet[secureRandom.nextInt(alphabet.length)] }
        val raw = String(chars)
        return "AQUA-${raw.substring(0, 4)}-${raw.substring(4, 8)}-${raw.substring(8, 12)}"
    }

    companion object {
        private const val PREFS_NAME = "aqua_own_auth_vault_prefs"
        private const val KEY_ENCRYPTED_REGISTRY = "enc_own_auth_registry_v1"
        private const val KEY_JVM_TEST_AES_KEY = "jvm_test_own_auth_aes"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "aqua_own_auth_master_v1"
        private const val AES_GCM = "AES/GCM/NoPadding"
        private const val PBKDF2_ALGO = "PBKDF2WithHmacSHA256"
        private const val PBKDF2_ITERATIONS = 65_536
        private const val HASH_BITS = 256
        private const val SALT_BYTES = 16
        private const val MAX_FAILED_ATTEMPTS = 5
        private const val COOLDOWN_MS = 30_000L
        private val REGISTRY_LOCK = Any()

        private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
        private val HANDLE_REGEX = Regex("^@[a-z0-9_]{3,24}$")

        private val _activeAccountFlow = MutableStateFlow<AquaOwnAccountSummary?>(null)
        val activeAccountFlow: StateFlow<AquaOwnAccountSummary?> = _activeAccountFlow.asStateFlow()

        private val _accountsFlow = MutableStateFlow<List<AquaOwnAccountSummary>>(emptyList())
        val accountsFlow: StateFlow<List<AquaOwnAccountSummary>> = _accountsFlow.asStateFlow()

        fun normalizeIdentifier(raw: String): String? {
            val cleaned = raw.trim().lowercase()
            return if (EMAIL_REGEX.matches(cleaned) || HANDLE_REGEX.matches(cleaned)) cleaned else null
        }

        fun deriveEmail(normalizedIdentifier: String): String {
            return if (normalizedIdentifier.startsWith("@")) {
                "${normalizedIdentifier.removePrefix("@")}@aqua.id"
            } else {
                normalizedIdentifier
            }
        }

        fun deriveOwnUid(normalizedIdentifier: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("aqua_own:$normalizedIdentifier".toByteArray(Charsets.UTF_8))
            val hex = digest.joinToString("") { "%02x".format(it) }
            return "aqua_${hex.take(24)}"
        }

        fun sanitizeDisplayName(raw: String): String? {
            val cleaned = raw.trim().replace(Regex("\\s+"), " ")
            return if (cleaned.length in 2..40) cleaned else null
        }

        fun validatePasswordStrength(password: String): String? {
            if (password.length < 8) return "Password must be at least 8 characters."
            if (password.length > 128) return "Password must be 128 characters or fewer."
            val hasLetter = password.any { it.isLetter() }
            val hasDigitOrSymbol = password.any { it.isDigit() || !it.isLetterOrDigit() }
            if (!hasLetter || !hasDigitOrSymbol) {
                return "Password must include at least one letter and one number or symbol."
            }
            return null
        }

        fun normalizeRecoveryKey(raw: String): String {
            return raw.trim().uppercase().removePrefix("AQUA-").replace(Regex("[^A-Z0-9]"), "")
        }
    }
}
