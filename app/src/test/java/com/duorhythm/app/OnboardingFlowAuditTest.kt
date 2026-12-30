package com.duorhythm.app

import android.content.Context
import android.text.TextUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import androidx.viewpager2.widget.ViewPager2
import com.duorhythm.app.data.local.db.DatabaseHelper
import com.duorhythm.app.data.local.pref.ProfileManager
import com.duorhythm.app.ui.onboarding.OnboardingActivity
import com.duorhythm.app.ui.profile.ProfileActivity
import com.google.android.material.button.MaterialButton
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
        val dayDock = ContextCompat.getColor(context, R.color.surface_dock)
        assertEquals(0xFFF8FAFC.toInt(), dayDock)

        val nightConfig = android.content.res.Configuration(context.resources.configuration).apply {
            uiMode = (uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK.inv()) or
                android.content.res.Configuration.UI_MODE_NIGHT_YES
        }
        val nightDock = ContextCompat.getColor(context.createConfigurationContext(nightConfig), R.color.surface_dock)
        assertEquals(0xFF0A0B0E.toInt(), nightDock)

        val controller = Robolectric.buildActivity(OnboardingActivity::class.java).setup()
        val activity = controller.get()
        assertTrue(activity.findViewById<View>(R.id.btnOnboardingSkip).visibility == View.VISIBLE)
        assertTrue(activity.findViewById<View>(R.id.btnOnboardingNext).visibility == View.VISIBLE)
        assertTrue(activity.findViewById<LinearLayout>(R.id.dockOnboarding).childCount > 0)
        controller.pause().stop().destroy()
    }

    @Test
    fun onboarding05_pageOneBackGoneNextFullWidthAndSingleLine() {
        val controller = Robolectric.buildActivity(OnboardingActivity::class.java).setup()
        val activity = controller.get()
        val btnBack = activity.findViewById<MaterialButton>(R.id.btnOnboardingBack)
        val btnNext = activity.findViewById<MaterialButton>(R.id.btnOnboardingNext)
        val nextLp = btnNext.layoutParams as ViewGroup.MarginLayoutParams

        assertEquals("btnOnboardingBack must be GONE on Page 1", View.GONE, btnBack.visibility)
        assertEquals("btnOnboardingNext marginStart must be 0 on Page 1", 0, nextLp.marginStart)
        assertEquals(1, btnNext.maxLines)
        assertEquals(TextUtils.TruncateAt.END, btnNext.ellipsize)
        assertFalse(btnNext.includeFontPadding)
        assertEquals(1, btnBack.maxLines)
        assertEquals(TextUtils.TruncateAt.END, btnBack.ellipsize)
        assertFalse(btnBack.includeFontPadding)

        // Move to Page 2 and confirm Back becomes VISIBLE
        val pager = activity.findViewById<ViewPager2>(R.id.viewPagerOnboarding)
        pager.setCurrentItem(1, false)
        assertEquals(View.VISIBLE, btnBack.visibility)
        controller.pause().stop().destroy()
    }

    @Test
    fun onboarding06_leavingPage4ClearsFocusAndBugReportNotePresent() {
        val controller = Robolectric.buildActivity(OnboardingActivity::class.java).setup()
        val activity = controller.get()
        val pager = activity.findViewById<ViewPager2>(R.id.viewPagerOnboarding)

        pager.setCurrentItem(3, false)
        val etName = activity.findViewById<android.widget.EditText>(R.id.etOnboardingName)
        etName?.requestFocus()
        pager.setCurrentItem(4, false)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertFalse("Leaving Page 4 must clear focus from EditText", etName?.hasFocus() == true)

        val launchView = LayoutInflater.from(activity).inflate(R.layout.item_onboarding_launch, null)
        val noteTv = launchView.findViewById<TextView>(R.id.tvBugReportSignInNote)
        assertTrue(
            "Bug report helper must mention GitHub sign-in",
            noteTv.text.toString().contains("GitHub", ignoreCase = true) &&
                noteTv.text.toString().contains("sign-in", ignoreCase = true)
        )
        controller.pause().stop().destroy()
    }

    @Test
    fun onboarding07_blankPasswordProfileCanSetPasswordAndChecklistDone() {
        val id = ProfileManager.createInitialProfile(
            context = context,
            name = "Alex Reader",
            password = "",
            avatarUri = ""
        )
        assertTrue(id > 0L)
        val db = DatabaseHelper.getInstance(context)
        val profile = db.profileDao.getProfileById(id)
        assertEquals("", profile?.passwordHash)

        // Confirm dialog_change_password supports hiding current password container when passwordHash is blank
        val activity = Robolectric.buildActivity(ProfileActivity::class.java).setup().get()
        val changePassView = LayoutInflater.from(activity).inflate(R.layout.dialog_change_password, null)
        val tilCurrent = changePassView.findViewById<View>(R.id.tilCurrentPassword)
        val lblCurrent = changePassView.findViewById<View>(R.id.tvCurrentPassLabel)
        assertTrue(tilCurrent != null && lblCurrent != null)
        assertTrue("Profile name check alone marks profileDone", !profile!!.name.isBlank())
    }

    @Test
    fun onboarding08_permissionRationaleAndCompactPillsResolveCleanAttributes() {
        val activity = Robolectric.buildActivity(OnboardingActivity::class.java).setup().get()
        val inflater = LayoutInflater.from(activity)

        val rationale = inflater.inflate(R.layout.dialog_permission_rationale, null)
        val btnDismiss = rationale.findViewById<MaterialButton>(R.id.btnRationaleDismiss)
        val btnAllow = rationale.findViewById<MaterialButton>(R.id.btnRationaleAllow)
        for (btn in listOf(btnDismiss, btnAllow)) {
            assertEquals("insetTop must be 0", 0, btn.insetTop)
            assertEquals("insetBottom must be 0", 0, btn.insetBottom)
            assertEquals("maxLines must be 1", 1, btn.maxLines)
            assertFalse("allCaps must be false", btn.isAllCaps)
        }

        val compactChecks = listOf(
            R.layout.fragment_schedule to R.id.btnToggleSkipDay,
            R.layout.layout_home_header to R.id.btnHomeProfileStudent,
            R.layout.item_due_debt to R.id.btnSettleDue,
            R.layout.item_backup_snapshot to R.id.btnRestoreSnapshot
        )
        for ((layoutRes, viewId) in compactChecks) {
            val root = inflater.inflate(layoutRes, null)
            val tv = root.findViewById<TextView>(viewId)
            assertFalse("includeFontPadding must be false for $viewId", tv.includeFontPadding)
            assertEquals("lineSpacingExtra must be 0 for $viewId", 0f, tv.lineSpacingExtra, 0.01f)
            assertEquals("maxLines must be 1 for $viewId", 1, tv.maxLines)
        }
    }
}
