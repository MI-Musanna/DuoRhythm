package com.duorhythm.app

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import androidx.viewpager2.widget.ViewPager2
import com.duorhythm.app.data.local.db.DatabaseHelper
import com.duorhythm.app.data.local.pref.ProfileManager
import com.duorhythm.app.ui.onboarding.OnboardingActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w360dp-h800dp-xxhdpi", shadows = [ShadowDatabaseHelper::class])
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class OnboardingFlowAuditTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        ShadowDatabaseHelper.reset()
        ProfileManager.invalidateCache()
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun onboarding01_activatesFivePageViewPagerWithVisibleHeaderDockAndDots() {
        val controller = Robolectric.buildActivity(OnboardingActivity::class.java).setup()
        val activity = controller.get()

        val header = activity.findViewById<View>(R.id.headerOnboarding)
        val pager = activity.findViewById<ViewPager2>(R.id.viewPagerOnboarding)
        val dock = activity.findViewById<View>(R.id.dockOnboarding)
        val stepText = activity.findViewById<TextView>(R.id.tvOnboardingStep)

        assertEquals("headerOnboarding must be visible", View.VISIBLE, header.visibility)
        assertEquals("viewPagerOnboarding must be visible", View.VISIBLE, pager.visibility)
        assertEquals("dockOnboarding must be visible", View.VISIBLE, dock.visibility)
        assertEquals("ViewPager2 must host exactly 5 pages", 5, pager.adapter?.itemCount)
        assertEquals("1 / 5", stepText.text.toString())

        for (dotId in listOf(R.id.dot1, R.id.dot2, R.id.dot3, R.id.dot4, R.id.dot5)) {
            assertEquals("Dot $dotId must be visible", View.VISIBLE, activity.findViewById<View>(dotId).visibility)
        }

        // Legacy single-page card must stay hidden
        val legacyRoot = activity.findViewById<View>(R.id.rootOnboarding)
        assertEquals(View.GONE, legacyRoot.visibility)

        controller.pause().stop().destroy()
    }

    @Test
    fun onboarding02_profileManagerCreateInitialProfileKeepsCompatAndPersistsExtras() {
        // 4-arg backward-compatibility call
        val id1 = ProfileManager.createInitialProfile(
            context = context,
            name = "Alex Student",
            password = "pass",
            avatarUri = ""
        )
        assertTrue(id1 > 0L)
        assertTrue(ProfileManager.isOnboardingCompleted(context))
        val db = DatabaseHelper.getInstance(context)
        val saved1 = db.profileDao.getProfileBySlot(1)
        assertEquals("Alex Student", saved1?.name)
        assertEquals("", saved1?.email)
        assertTrue("Password must be PBKDF2 hashed, never plaintext", saved1?.passwordHash?.startsWith("pbkdf2_") == true)

        // Extended call with optional email, institution, department, semester
        val id2 = ProfileManager.createInitialProfile(
            context = context,
            name = "  Jordan Dev  ",
            password = "secret",
            avatarUri = "/tmp/avatar.png",
            email = "  jordan@example.com  ",
            institution = "  MIT  ",
            department = "  CS  ",
            semester = "  Fall 2026  "
        )
        assertTrue(id2 > 0L)
        val saved2 = db.profileDao.getProfileBySlot(1)
        assertEquals("Jordan Dev", saved2?.name)
        assertEquals("jordan@example.com", saved2?.email)
        assertEquals("MIT", saved2?.institution)
        assertEquals("CS", saved2?.department)
        assertEquals("Fall 2026", saved2?.semester)
        assertTrue(saved2?.passwordHash?.startsWith("pbkdf2_") == true)
    }

    @Test
    fun onboarding03_bugReportUrlBuilderEncodesFieldsAndContainsNoSecrets() {
        val url = OnboardingActivity.buildBugReportUrl(
            versionName = "2.0.13-beta",
            sdkInt = 34,
            model = "Pixel 7 Pro"
        )
        assertTrue("Must point to DuoRhythm issues/new: $url", url.startsWith("https://github.com/MI-Musanna/DuoRhythm/issues/new?"))
        assertTrue("Must contain versionName", url.contains("2.0.13-beta"))
        assertTrue("Must contain SDK int", url.contains("34"))
        assertTrue("Must URL-encode device model spaces", url.contains("Pixel") && !url.contains(" "))
        assertFalse("Must never contain tokens or passwords", url.contains("ghp_") || url.contains("Bearer"))
    }

    @Test
    fun onboarding04_dockControlsStayVisibleAndThemeColorIntact() {
        val surfaceDock = ContextCompat.getColor(context, R.color.surface_dock)
        assertEquals(0xFF0A0B0E.toInt(), surfaceDock)
        val controller = Robolectric.buildActivity(OnboardingActivity::class.java).setup()
        val activity = controller.get()
        assertTrue(activity.findViewById<View>(R.id.btnOnboardingSkip).visibility == View.VISIBLE)
        assertTrue(activity.findViewById<View>(R.id.btnOnboardingNext).visibility == View.VISIBLE)
        assertTrue(activity.findViewById<LinearLayout>(R.id.dockOnboarding).childCount > 0)
        controller.pause().stop().destroy()
    }
}
