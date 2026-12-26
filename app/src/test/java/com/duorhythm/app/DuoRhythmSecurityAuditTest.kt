package com.duorhythm.app

import android.content.Context
import android.os.Environment
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import com.duorhythm.app.data.local.pref.ProfileManager
import com.duorhythm.app.ui.portal.StudentSubjectDetailActivity
import com.duorhythm.app.util.ProfileAvatarHelper
import com.duorhythm.app.util.UpdateManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.SQLiteMode
import java.io.File
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w412dp-h915dp-xxhdpi")
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class DuoRhythmSecurityAuditTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    private fun legacySha256(plain: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(plain.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    @Test
    fun sec01_pbkdf2HashingDistinctSaltsNoPlaintextAndNoRawHashBypass() {
        val h1 = ProfileManager.hashPassword("SecretPass#42")
        val h2 = ProfileManager.hashPassword("SecretPass#42")
        assertTrue("Hash must use pbkdf2_sha256 prefix on API 33", h1.startsWith("pbkdf2_sha256$100000$"))
        assertNotEquals("Salted hashes must differ for identical inputs", h1, h2)
        assertFalse("Hash must not equal plaintext", h1 == "SecretPass#42")

        // Real password succeeds with no upgrade needed
        val (okReal, upgradeReal) = ProfileManager.verifyPassword("SecretPass#42", h1)
        assertTrue(okReal)
        assertNull(upgradeReal)

        // Wrong password rejected
        val (okWrong, _) = ProfileManager.verifyPassword("WrongPass", h1)
        assertFalse(okWrong)

        // Raw hash bypass MUST be rejected for both PBKDF2 and legacy SHA-256
        val (okRawPbkdf2, _) = ProfileManager.verifyPassword(h1, h1)
        assertFalse("Raw PBKDF2 hash string must not authenticate", okRawPbkdf2)

        val legacy = legacySha256("MyOldPin2026")
        val (okRawLegacy, _) = ProfileManager.verifyPassword(legacy, legacy)
        assertFalse("Raw legacy SHA-256 hex must not authenticate", okRawLegacy)

        // Legacy SHA-256 still verifies real password and returns PBKDF2 upgrade hash
        val (okLegacy, upgraded) = ProfileManager.verifyPassword("MyOldPin2026", legacy)
        assertTrue("Legacy SHA-256 password must still verify for zero-lockout migration", okLegacy)
        assertNotNull("Legacy match must emit PBKDF2 upgrade hash", upgraded)
        assertTrue(upgraded!!.startsWith("pbkdf2_sha256$100000$"))
        val (okAfterUpgrade, upgradeAgain) = ProfileManager.verifyPassword("MyOldPin2026", upgraded)
        assertTrue(okAfterUpgrade)
        assertNull(upgradeAgain)
    }

    @Test
    fun sec02_fileProviderExposesOnlyScopedSubdirectories() {
        val authority = "${context.packageName}.fileprovider"

        // Legitimate subdirectories MUST succeed
        val exportsFile = File(context.cacheDir, "exports/schedule.png").apply { parentFile?.mkdirs(); writeText("x") }
        val updatesFile = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "v2.0.2-beta.apk").apply { parentFile?.mkdirs(); writeText("x") }
        val materialFile = File(context.filesDir, "materials/lec1.pdf").apply { parentFile?.mkdirs(); writeText("x") }
        val snapshotFile = File(context.getExternalFilesDir(null), "DuoRhythm_Snapshots/snap.json").apply { parentFile?.mkdirs(); writeText("x") }

        assertNotNull(FileProvider.getUriForFile(context, authority, exportsFile))
        assertNotNull(FileProvider.getUriForFile(context, authority, updatesFile))
        assertNotNull(FileProvider.getUriForFile(context, authority, materialFile))
        assertNotNull(FileProvider.getUriForFile(context, authority, snapshotFile))

        // Sensitive internal paths MUST throw IllegalArgumentException
        val dbFile = File(context.filesDir.parentFile, "databases/duorhythm.db").apply { parentFile?.mkdirs(); writeText("x") }
        val prefsFile = File(context.filesDir.parentFile, "shared_prefs/duorhythm_prefs.xml").apply { parentFile?.mkdirs(); writeText("x") }
        val rootFile = File("/data/data/com.duorhythm.app/databases/duorhythm.db")

        for (blocked in listOf(dbFile, prefsFile, rootFile)) {
            try {
                FileProvider.getUriForFile(context, authority, blocked)
                fail("FileProvider MUST block sensitive path: ${blocked.path}")
            } catch (_: IllegalArgumentException) {
                // Expected
            }
        }
    }

    @Test
    fun sec03_updateManagerRedirectAllowlistAndHttpsOnly() {
        val base = "https://github.com/MI-Musanna/DuoRhythm/releases/download/v2.0.2-beta/DuoRhythm-v2.0.2-beta.apk"

        // Trusted HTTPS hosts allowed
        assertEquals(
            "https://github.com/MI-Musanna/DuoRhythm/releases/latest",
            UpdateManager.resolveAndValidateRedirectUrl(base, "https://github.com/MI-Musanna/DuoRhythm/releases/latest")
        )
        assertEquals(
            "https://objects.githubusercontent.com/asset/123",
            UpdateManager.resolveAndValidateRedirectUrl(base, "https://objects.githubusercontent.com/asset/123")
        )
        assertEquals(
            "https://release-assets.githubusercontent.com/asset/456",
            UpdateManager.resolveAndValidateRedirectUrl(base, "https://release-assets.githubusercontent.com/asset/456")
        )
        // Relative redirect resolved against trusted HTTPS base
        assertEquals(
            "https://github.com/MI-Musanna/DuoRhythm/releases/tag/v2.0.2-beta",
            UpdateManager.resolveAndValidateRedirectUrl(base, "/MI-Musanna/DuoRhythm/releases/tag/v2.0.2-beta")
        )

        // Downgrade & spoofed hosts rejected
        assertNull(UpdateManager.resolveAndValidateRedirectUrl(base, "http://github.com/MI-Musanna/DuoRhythm/releases/latest"))
        assertNull(UpdateManager.resolveAndValidateRedirectUrl(base, "https://evil.example/malware.apk"))
        assertNull(UpdateManager.resolveAndValidateRedirectUrl(base, "https://github.com.evil.example/malware.apk"))
    }

    @Test
    fun sec04_materialFilenameSanitizerAndAvatarPathTraversalGuard() {
        assertEquals("notes.pdf", StudentSubjectDetailActivity.sanitizeDisplayFileName("../../databases/notes.pdf"))
        assertEquals("evil.pdf", StudentSubjectDetailActivity.sanitizeDisplayFileName("..\\..\\evil.pdf"))
        assertEquals("hidden.txt", StudentSubjectDetailActivity.sanitizeDisplayFileName("...hidden.txt"))
        assertEquals("material", StudentSubjectDetailActivity.sanitizeDisplayFileName("///"))

        // Allowed avatar inside workspace_avatars/
        val wsDir = File(context.filesDir, "workspace_avatars").apply { mkdirs() }
        val goodAvatar = File(wsDir, "avatar_slot_1_ok.jpg").apply { writeText("img") }
        assertEquals(
            goodAvatar.canonicalPath,
            ProfileAvatarHelper.resolveAvatarFile(context, 1L, goodAvatar.absolutePath)?.canonicalPath
        )

        // Allowed legacy avatar_profile_1.jpg directly in filesDir
        val legacyAvatar = File(context.filesDir, "avatar_profile_1.jpg").apply { writeText("img") }
        assertEquals(
            legacyAvatar.canonicalPath,
            ProfileAvatarHelper.resolveAvatarFile(context, 1L, legacyAvatar.absolutePath)?.canonicalPath
        )

        // Traversal & non-avatar files MUST be rejected
        val dbFile = File(context.filesDir.parentFile, "databases/duorhythm.db").apply { parentFile?.mkdirs(); writeText("db") }
        val prefsFile = File(context.filesDir.parentFile, "shared_prefs/duorhythm_prefs.xml").apply { parentFile?.mkdirs(); writeText("xml") }
        assertNull(ProfileAvatarHelper.resolveAvatarFile(context, 1L, "../databases/duorhythm.db"))
        assertNull(ProfileAvatarHelper.resolveAvatarFile(context, 1L, dbFile.absolutePath))
        assertNull(ProfileAvatarHelper.resolveAvatarFile(context, 1L, prefsFile.absolutePath))
        assertNull(ProfileAvatarHelper.resolveAvatarFile(context, 1L, "shared_prefs/duorhythm_prefs.xml"))
    }
}
