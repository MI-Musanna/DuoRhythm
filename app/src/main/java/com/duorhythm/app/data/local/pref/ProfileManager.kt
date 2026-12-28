package com.duorhythm.app.data.local.pref

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import database.entities.ProfileEntity
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

object ProfileManager {

    const val PREFS_NAME = "duorhythm_profile_prefs"
    const val KEY_ACTIVE_PROFILE_ID = "active_profile_id"
    const val KEY_ONBOARDING_COMPLETED = "is_onboarding_completed"

    @Volatile
    private var cachedActiveProfileId: Long? = null

    fun invalidateCache() {
        cachedActiveProfileId = null
    }

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun getActiveProfileId(context: Context? = null): Long {
        cachedActiveProfileId?.let { return it }
        val ctx = context ?: try { com.duorhythm.app.DuoRhythmApp.instance } catch (_: Throwable) { null }
        if (ctx == null) return 1L
        val id = try {
            getPrefs(ctx).getLong(KEY_ACTIVE_PROFILE_ID, 1L)
        } catch (_: ClassCastException) {
            try {
                getPrefs(ctx).getInt(KEY_ACTIVE_PROFILE_ID, 1).toLong()
            } catch (_: Exception) {
                1L
            }
        } catch (_: Throwable) {
            1L
        }
        val resolvedId = if (id <= 0L) 1L else id
        cachedActiveProfileId = resolvedId
        return resolvedId
    }

    fun switchProfile(context: Context, newSlot: Int) {
        val slotLong = newSlot.toLong()
        cachedActiveProfileId = slotLong
        getPrefs(context).edit().putLong(KEY_ACTIVE_PROFILE_ID, slotLong).apply()
        com.duorhythm.app.data.repository.ProfileRepository.refreshProfiles(context)
    }

    fun setActiveProfileId(context: Context, id: Long) {
        val resolvedId = if (id <= 0L) 1L else id
        cachedActiveProfileId = resolvedId
        getPrefs(context).edit().putLong(KEY_ACTIVE_PROFILE_ID, resolvedId).apply()
        com.duorhythm.app.data.repository.ProfileRepository.refreshProfiles(context)
    }

    fun isOnboardingCompleted(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_ONBOARDING_COMPLETED, false)
    }

    fun setOnboardingCompleted(context: Context, completed: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_ONBOARDING_COMPLETED, completed).apply()
    }

    fun createInitialProfile(
        context: Context,
        name: String,
        password: String,
        avatarUri: String = "",
        email: String = "",
        institution: String = "",
        department: String = "",
        semester: String = ""
    ): Long {
        val dbHelper = com.duorhythm.app.data.local.db.DatabaseHelper.getInstance(context)
        val existingSlot1 = dbHelper.profileDao.getProfileBySlot(1)
        val passwordHash = if (password.isNotBlank()) hashPassword(password) else ""
        val profile = ProfileEntity(
            id = existingSlot1?.id ?: 0L,
            slotNumber = 1,
            name = name.trim().ifBlank { "Scholar" },
            email = email.trim(),
            passwordHash = passwordHash,
            institution = institution.trim(),
            department = department.trim(),
            semester = semester.trim(),
            avatarUri = avatarUri.ifBlank { null } ?: existingSlot1?.avatarUri,
            rememberEmail = email.trim().isNotEmpty()
        )
        val id = if (existingSlot1 != null) {
            dbHelper.profileDao.updateProfile(profile)
            existingSlot1.id
        } else {
            dbHelper.profileDao.insertProfile(profile)
        }
        val finalId = if (id <= 0L) 1L else id
        setActiveProfileId(context, finalId)
        syncUserProfile(context, profile.copy(id = finalId))
        setOnboardingCompleted(context, true)
        return finalId
    }

    private const val PBKDF2_ITERATIONS = 100_000
    private const val PBKDF2_KEY_BITS = 256
    private const val PBKDF2_SALT_BYTES = 16
    private const val PREFIX_PBKDF2_SHA256 = "pbkdf2_sha256"
    private const val PREFIX_PBKDF2_SHA1 = "pbkdf2_sha1"
    private val LEGACY_SHA256_REGEX = Regex("^[0-9a-fA-F]{64}$")

    private fun ByteArray.toLowerHex(): String = joinToString("") { "%02x".format(it) }

    private fun String.hexToBytesOrNull(): ByteArray? {
        if (length % 2 != 0 || isEmpty()) return null
        return try {
            ByteArray(length / 2) { i ->
                substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        } catch (_: NumberFormatException) {
            null
        }
    }

    private fun pbkdf2Derive(password: String, salt: ByteArray, iterations: Int, algorithm: String): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, PBKDF2_KEY_BITS)
        return try {
            val factory = SecretKeyFactory.getInstance(algorithm)
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun legacySha256Hex(password: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(password.toByteArray(Charsets.UTF_8)).toLowerHex()
    }

    /**
     * Produces a salted PBKDF2 hash string: `pbkdf2_sha256$<iter>$<saltHex>$<hashHex>`
     * on API 26+ (or `pbkdf2_sha1$...` on API 24-25). Fails closed on crypto error;
     * never returns plaintext.
     */
    fun hashPassword(password: String): String {
        val salt = ByteArray(PBKDF2_SALT_BYTES)
        SecureRandom().nextBytes(salt)
        val (prefix, algorithm) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PREFIX_PBKDF2_SHA256 to "PBKDF2WithHmacSHA256"
        } else {
            PREFIX_PBKDF2_SHA1 to "PBKDF2WithHmacSHA1"
        }
        val derived = try {
            pbkdf2Derive(password, salt, PBKDF2_ITERATIONS, algorithm)
        } catch (e: Exception) {
            throw IllegalStateException("Password hashing unavailable", e)
        }
        return "$prefix$$PBKDF2_ITERATIONS$${salt.toLowerHex()}$${derived.toLowerHex()}"
    }

    /**
     * Verifies [enteredPassword] against [storedHash] using constant-time comparison.
     *
     * Returns `(isValid, upgradedHashIfLegacy)`:
     * - Rejects blank inputs and rejects raw-hash self-equality.
     * - Supports `pbkdf2_sha256$...` and `pbkdf2_sha1$...`.
     * - Supports legacy 64-char SHA-256 hex digests for zero-lockout login, returning
     *   a newly generated salted PBKDF2 hash to persist immediately.
     */
    fun verifyPassword(enteredPassword: String, storedHash: String): Pair<Boolean, String?> {
        if (enteredPassword.isBlank() || storedHash.isBlank()) return false to null
        // Close raw-hash bypass: never treat entering the stored hash string itself as valid
        if (enteredPassword == storedHash) return false to null

        if (storedHash.startsWith("$PREFIX_PBKDF2_SHA256$") || storedHash.startsWith("$PREFIX_PBKDF2_SHA1$")) {
            val parts = storedHash.split("$")
            if (parts.size != 4) return false to null
            val algorithm = when (parts[0]) {
                PREFIX_PBKDF2_SHA256 -> "PBKDF2WithHmacSHA256"
                PREFIX_PBKDF2_SHA1 -> "PBKDF2WithHmacSHA1"
                else -> return false to null
            }
            val iterations = parts[1].toIntOrNull()?.takeIf { it > 0 } ?: return false to null
            val salt = parts[2].hexToBytesOrNull() ?: return false to null
            val expected = parts[3].hexToBytesOrNull() ?: return false to null
            return try {
                val actual = pbkdf2Derive(enteredPassword, salt, iterations, algorithm)
                val match = MessageDigest.isEqual(actual, expected)
                match to null
            } catch (_: Exception) {
                false to null
            }
        }

        if (LEGACY_SHA256_REGEX.matches(storedHash)) {
            return try {
                val expected = storedHash.lowercase(java.util.Locale.US).hexToBytesOrNull() ?: return false to null
                val actual = MessageDigest.getInstance("SHA-256").digest(enteredPassword.toByteArray(Charsets.UTF_8))
                if (MessageDigest.isEqual(actual, expected)) {
                    true to hashPassword(enteredPassword)
                } else {
                    false to null
                }
            } catch (_: Exception) {
                false to null
            }
        }

        return false to null
    }

    fun syncUserProfile(context: Context) {
        val dbHelper = com.duorhythm.app.data.local.db.DatabaseHelper.getInstance(context)
        val activeId = getActiveProfileId(context)
        val activeProfile = dbHelper.profileDao.getProfileById(activeId) ?: dbHelper.profileDao.getProfileBySlot(1)
        if (activeProfile != null) {
            syncUserProfile(context, activeProfile)
        }
    }

    fun syncUserProfile(context: Context, profile: ProfileEntity) {
        if (profile.name.isNotBlank()) {
            UserProfileManager.setUserName(context, profile.name)
        }
        if (profile.institution.isNotBlank()) {
            UserProfileManager.setInstitutionName(context, profile.institution)
        }
        if (profile.department.isNotBlank()) {
            UserProfileManager.setAcademicFaculty(context, profile.department)
        }
        UserProfileManager.setAvatarUri(context, profile.avatarUri ?: "")
    }
}
