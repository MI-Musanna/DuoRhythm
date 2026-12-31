package com.duorhythm.app

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.view.LayoutInflater
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.test.core.app.ApplicationProvider
import com.duorhythm.app.data.local.pref.ThemeManager
import com.duorhythm.app.ui.views.NeonWaveBottomNavView
import com.duorhythm.app.ui.views.SpeedDialFabView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.SQLiteMode
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w360dp-h800dp-xxhdpi", shadows = [ShadowDatabaseHelper::class])
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class ThemeParityAndContrastAuditTest {

    private fun parseColorKeys(file: File): Map<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("color")
        val map = linkedMapOf<String, String>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i)
            val name = el.attributes.getNamedItem("name").nodeValue
            val value = el.textContent.trim()
            map[name] = value
        }
        return map
    }

    private fun relativeLuminance(colorInt: Int): Double {
        fun channel(c: Int): Double {
            val s = c / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(Color.red(colorInt)) +
            0.7152 * channel(Color.green(colorInt)) +
            0.0722 * channel(Color.blue(colorInt))
    }

    private fun contrastRatio(fg: Int, bg: Int): Double {
        val l1 = relativeLuminance(fg)
        val l2 = relativeLuminance(bg)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    private fun contextForNight(isNight: Boolean): Context {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val config = Configuration(base.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                if (isNight) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        }
        return base.createConfigurationContext(config)
    }

    @Test
    fun theme01_exactKeyParityBetweenDayAndNightColorsXml() {
        val dayFile = listOf(File("src/main/res/values/colors.xml"), File("app/src/main/res/values/colors.xml")).first { it.exists() }
        val nightFile = listOf(File("src/main/res/values-night/colors.xml"), File("app/src/main/res/values-night/colors.xml")).first { it.exists() }

        val dayKeys = parseColorKeys(dayFile).keys
        val nightKeys = parseColorKeys(nightFile).keys
        val missingInNight = dayKeys - nightKeys
        val missingInDay = nightKeys - dayKeys

        assertTrue("Keys missing in values-night/colors.xml: $missingInNight", missingInNight.isEmpty())
        assertTrue("Keys missing in values/colors.xml: $missingInDay", missingInDay.isEmpty())
    }

    @Test
    fun theme02_darkModeTokensMatchV2014ObsidianBaseline() {
        val nightCtx = contextForNight(isNight = true)
        assertEquals(0xFF0A0B0E.toInt(), ContextCompat.getColor(nightCtx, R.color.bg_root_obsidian))
        assertEquals(0xFF0A0B0E.toInt(), ContextCompat.getColor(nightCtx, R.color.surface_dock))
        assertEquals(0xFF14171F.toInt(), ContextCompat.getColor(nightCtx, R.color.surface_card_slate))
        assertEquals(0xFF1E222D.toInt(), ContextCompat.getColor(nightCtx, R.color.surface_card_elevated))
        assertEquals(0xFF2B303E.toInt(), ContextCompat.getColor(nightCtx, R.color.border_glass_stroke))
        assertEquals(0xFFF1F5F9.toInt(), ContextCompat.getColor(nightCtx, R.color.text_primary_white))
        assertEquals(0xFF38BDF8.toInt(), ContextCompat.getColor(nightCtx, R.color.accent_cyan_primary))
        assertEquals(0xFF10B981.toInt(), ContextCompat.getColor(nightCtx, R.color.accent_emerald_work))
        assertEquals(0xFF0A0B0E.toInt(), ContextCompat.getColor(nightCtx, R.color.on_primary))
    }

    @Test
    fun theme03_lightModeMeetsWcagAaContrastAndDarkOnPrimaryContrast() {
        val dayCtx = contextForNight(isNight = false)
        val nightCtx = contextForNight(isNight = true)

        val whiteBg = Color.parseColor("#FFFFFF")
        val slateBg = Color.parseColor("#F8FAFC")
        val elevatedBg = Color.parseColor("#F1F5F9")

        // Primary text >= 4.5:1 on white and #F8FAFC
        for (resId in listOf(R.color.text_primary, R.color.text_primary_white, R.color.text_white_hero)) {
            val fg = ContextCompat.getColor(dayCtx, resId)
            assertTrue("Primary text $resId contrast on white >= 4.5", contrastRatio(fg, whiteBg) >= 4.5)
            assertTrue("Primary text $resId contrast on #F8FAFC >= 4.5", contrastRatio(fg, slateBg) >= 4.5)
        }

        // Secondary text >= 4.5:1 on white and #F8FAFC
        for (resId in listOf(R.color.text_secondary, R.color.text_secondary_slate, R.color.text_slate_sub)) {
            val fg = ContextCompat.getColor(dayCtx, resId)
            assertTrue("Secondary text $resId contrast on white >= 4.5", contrastRatio(fg, whiteBg) >= 4.5)
            assertTrue("Secondary text $resId contrast on #F8FAFC >= 4.5", contrastRatio(fg, slateBg) >= 4.5)
        }

        // Muted text >= 4.5:1 on white, #F8FAFC, and #F1F5F9
        for (resId in listOf(R.color.text_tertiary_muted, R.color.text_muted_dim)) {
            val fg = ContextCompat.getColor(dayCtx, resId)
            assertTrue("Muted text $resId contrast on white >= 4.5", contrastRatio(fg, whiteBg) >= 4.5)
            assertTrue("Muted text $resId contrast on #F8FAFC >= 4.5", contrastRatio(fg, slateBg) >= 4.5)
            assertTrue("Muted text $resId contrast on #F1F5F9 >= 4.5", contrastRatio(fg, elevatedBg) >= 4.5)
        }

        // Student & Work accents >= 4.5:1 on white in Light Mode
        val dayCyan = ContextCompat.getColor(dayCtx, R.color.accent_cyan_primary)
        val dayEmerald = ContextCompat.getColor(dayCtx, R.color.accent_emerald_work)
        val dayOnPrimary = ContextCompat.getColor(dayCtx, R.color.on_primary)
        assertTrue("Light Student accent on white >= 4.5", contrastRatio(dayCyan, whiteBg) >= 4.5)
        assertTrue("Light Work accent on white >= 4.5", contrastRatio(dayEmerald, whiteBg) >= 4.5)
        assertTrue("Light on_primary on Student accent >= 4.5", contrastRatio(dayOnPrimary, dayCyan) >= 4.5)
        assertTrue("Light on_primary on Work accent >= 4.5", contrastRatio(dayOnPrimary, dayEmerald) >= 4.5)

        // Dark mode on_primary contrast >= 4.5:1 on Student & Work accents
        val nightCyan = ContextCompat.getColor(nightCtx, R.color.accent_cyan_primary)
        val nightEmerald = ContextCompat.getColor(nightCtx, R.color.accent_emerald_work)
        val nightOnPrimary = ContextCompat.getColor(nightCtx, R.color.on_primary)
        assertTrue("Dark on_primary on Student accent >= 4.5", contrastRatio(nightOnPrimary, nightCyan) >= 4.5)
        assertTrue("Dark on_primary on Work accent >= 4.5", contrastRatio(nightOnPrimary, nightEmerald) >= 4.5)
    }

    @Test
    fun theme04_obsoleteDuplicateLayoutsRemoved() {
        val layoutDir = listOf(File("src/main/res/layout"), File("app/src/main/res/layout")).first { it.exists() }
        val deleted = listOf(
            "activity_settings_hub.xml",
            "dialog_create_profile.xml",
            "dialog_edit_profile.xml",
            "dialog_verify_credentials.xml",
            "bottom_sheet_export_exams.xml",
            "layout_bottom_nav.xml",
            "item_attendance_course.xml",
            "fragment_portal_exams.xml",
            "dialog_about_developer.xml"
        )
        for (name in deleted) {
            assertTrue("$name must be deleted", !File(layoutDir, name).exists())
        }
    }

    @Test
    fun theme05_activeLayoutsUseSemanticTokensWithoutHardcodedDarkOrStaticText() {
        val layoutDir = listOf(File("src/main/res/layout"), File("app/src/main/res/layout")).first { it.exists() }
        val darkOledExempt = setOf(
            "widget_academic_hub.xml",
            "widget_exam_glance.xml",
            "widget_schedule_dashboard.xml",
            "widget_timetable_glance.xml",
            "item_bank_card.xml"
        )
        val staticDangerButtonTextAllowlist = setOf(
            "bottom_sheet_export_history.xml", // btnDeleteBatch on @color/accent_rose_danger
            "fragment_calendar.xml" // btnLogAllAbsent on #DC2626
        )
        val attrHexRegex = Regex(
            """(android:background|app:cardBackgroundColor|app:boxBackgroundColor|app:strokeColor|app:boxStrokeColor|app:titleTextColor|app:chipBackgroundColor|app:trackColor|android:textColorHint|app:tint|app:navigationIconTint)="(#0A0B0E|#0A1322|#0F172A|#14171F|#1C2230|#1E222D|#1E293B|#2B303E|#181C26|#334155|#475569|#64748B|#94A3B8|#CBD5E1|#E2E8F0|#F1F5F9|#F8FAFC|#FFFFFF|#FFFFFFFF|#000000|@color/white|@android:color/white|@color/black|@android:color/black)"""",
            RegexOption.IGNORE_CASE
        )
        val staticTextRegex = Regex(
            """android:textColor="(#FFFFFF|#FFFFFFFF|#F8FAFC|#0A0B0E|#000000|@color/white|@android:color/white|@color/black|@android:color/black)"""",
            RegexOption.IGNORE_CASE
        )

        val violations = mutableListOf<String>()
        layoutDir.listFiles { f -> f.extension == "xml" }?.sortedBy { it.name }?.forEach { file ->
            if (file.name in darkOledExempt) return@forEach
            val lines = file.readLines()
            var inIgnoredTag = false
            lines.forEachIndexed { idx, line ->
                if (line.contains("theme-ignore:")) {
                    inIgnoredTag = true
                    return@forEachIndexed
                }
                if (inIgnoredTag) {
                    if (line.contains("/>") || line.contains("</")) {
                        inIgnoredTag = false
                    }
                    return@forEachIndexed
                }
                attrHexRegex.find(line)?.let { m ->
                    violations.add("${file.name}:${idx + 1} hardcoded ${m.groupValues[1]}=${m.groupValues[2]}")
                }
                if (file.name !in staticDangerButtonTextAllowlist) {
                    staticTextRegex.find(line)?.let { m ->
                        violations.add("${file.name}:${idx + 1} static textColor=${m.groupValues[1]}")
                    }
                }
            }
        }
        assertTrue("Active layout token violations:\n${violations.joinToString("\n")}", violations.isEmpty())
    }

    @Test
    fun theme06_themeManagerDefaultsToSystemAndReadsStringOrLegacyIntSafely() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences(ThemeManager.PREFS_NAME, Context.MODE_PRIVATE)

        // Unset preference defaults safely to THEME_SYSTEM ("Follow System")
        prefs.edit().clear().commit()
        assertEquals(ThemeManager.THEME_SYSTEM, ThemeManager.getSavedThemeMode(ctx))
        assertEquals(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM, ThemeManager.getNightMode(ctx))
        assertEquals("Follow System", ThemeManager.getThemeDisplayLabel(ThemeManager.getSavedThemeMode(ctx)))

        // String values (explicit user preferences preserved)
        prefs.edit().putString(ThemeManager.KEY_THEME_MODE, ThemeManager.THEME_SYSTEM).commit()
        assertEquals(ThemeManager.THEME_SYSTEM, ThemeManager.getSavedThemeMode(ctx))
        assertEquals(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM, ThemeManager.getNightMode(ctx))

        prefs.edit().putString(ThemeManager.KEY_THEME_MODE, ThemeManager.THEME_LIGHT).commit()
        assertEquals(ThemeManager.THEME_LIGHT, ThemeManager.getSavedThemeMode(ctx))
        assertEquals(AppCompatDelegate.MODE_NIGHT_NO, ThemeManager.getNightMode(ctx))

        prefs.edit().putString(ThemeManager.KEY_THEME_MODE, ThemeManager.THEME_DARK).commit()
        assertEquals(ThemeManager.THEME_DARK, ThemeManager.getSavedThemeMode(ctx))
        assertEquals(AppCompatDelegate.MODE_NIGHT_YES, ThemeManager.getNightMode(ctx))

        // Legacy Int values (must not throw ClassCastException)
        prefs.edit().putInt(ThemeManager.KEY_THEME_MODE, AppCompatDelegate.MODE_NIGHT_NO).commit()
        assertEquals(ThemeManager.THEME_LIGHT, ThemeManager.getSavedThemeMode(ctx))
        prefs.edit().putInt(ThemeManager.KEY_THEME_MODE, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM).commit()
        assertEquals(ThemeManager.THEME_SYSTEM, ThemeManager.getSavedThemeMode(ctx))
        prefs.edit().putInt(ThemeManager.KEY_THEME_MODE, AppCompatDelegate.MODE_NIGHT_YES).commit()
        assertEquals(ThemeManager.THEME_DARK, ThemeManager.getSavedThemeMode(ctx))

        // applySavedTheme honors saved mode (not locked to MODE_NIGHT_YES)
        prefs.edit().putString(ThemeManager.KEY_THEME_MODE, ThemeManager.THEME_LIGHT).commit()
        ThemeManager.applySavedTheme(ctx)
        assertEquals(AppCompatDelegate.MODE_NIGHT_NO, AppCompatDelegate.getDefaultNightMode())

        prefs.edit().putString(ThemeManager.KEY_THEME_MODE, ThemeManager.THEME_DARK).commit()
        ThemeManager.applySavedTheme(ctx)
        assertEquals(AppCompatDelegate.MODE_NIGHT_YES, AppCompatDelegate.getDefaultNightMode())

        // Reset back to system default
        ThemeManager.setThemeMode(ctx, ThemeManager.THEME_SYSTEM)
        assertEquals(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM, AppCompatDelegate.getDefaultNightMode())
    }

    @Test
    fun theme07_isNightActiveMatchesDayAndNightConfigurations() {
        val dayCtx = contextForNight(isNight = false)
        val nightCtx = contextForNight(isNight = true)
        assertFalse(ThemeManager.isNightActive(dayCtx))
        assertTrue(ThemeManager.isNightActive(nightCtx))
    }

    @Test
    fun theme08_applySystemBarAppearanceSetsBarColorsAndIconAppearance() {
        val prevMode = AppCompatDelegate.getDefaultNightMode()
        try {
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
            val activity = Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity::class.java).create().get()
            activity.resources.configuration.uiMode =
                (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                    Configuration.UI_MODE_NIGHT_NO

            ThemeManager.applySystemBarAppearance(activity, transparentBars = true)
            assertEquals(Color.TRANSPARENT, activity.window.statusBarColor)
            assertEquals(Color.TRANSPARENT, activity.window.navigationBarColor)
            val controllerDay = WindowInsetsControllerCompat(activity.window, activity.window.decorView)
            assertTrue(controllerDay.isAppearanceLightStatusBars)
            assertTrue(controllerDay.isAppearanceLightNavigationBars)

            ThemeManager.applySystemBarAppearance(activity, transparentBars = false)
            val expectedDock = ContextCompat.getColor(activity, R.color.surface_dock)
            assertEquals(expectedDock, activity.window.statusBarColor)
            assertEquals(expectedDock, activity.window.navigationBarColor)

            // Night configuration -> light icons false
            activity.resources.configuration.uiMode =
                (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                    Configuration.UI_MODE_NIGHT_YES
            ThemeManager.applySystemBarAppearance(activity, transparentBars = false)
            val controllerNight = WindowInsetsControllerCompat(activity.window, activity.window.decorView)
            assertFalse(controllerNight.isAppearanceLightStatusBars)
            assertFalse(controllerNight.isAppearanceLightNavigationBars)
        } finally {
            AppCompatDelegate.setDefaultNightMode(prevMode)
        }
    }

    @Test
    fun theme09_dayAndNightCustomViewsAndLayoutsInflateCleanly() {
        val dayCtx = contextForNight(isNight = false)
        val nightCtx = contextForNight(isNight = true)
        dayCtx.setTheme(R.style.Theme_DuoRhythm)
        nightCtx.setTheme(R.style.Theme_DuoRhythm)

        // Core tokens differ properly between Day and Night
        assertNotEquals(
            ContextCompat.getColor(dayCtx, R.color.surface_card_slate),
            ContextCompat.getColor(nightCtx, R.color.surface_card_slate)
        )
        assertNotEquals(
            ContextCompat.getColor(dayCtx, R.color.text_primary_white),
            ContextCompat.getColor(nightCtx, R.color.text_primary_white)
        )
        assertNotEquals(
            ContextCompat.getColor(dayCtx, R.color.nav_icon_inactive),
            ContextCompat.getColor(nightCtx, R.color.nav_icon_inactive)
        )
        assertNotEquals(
            ContextCompat.getColor(dayCtx, R.color.header_divider_subtle),
            ContextCompat.getColor(nightCtx, R.color.header_divider_subtle)
        )

        // Custom views instantiate in both Day and Night
        assertNotNull(NeonWaveBottomNavView(dayCtx))
        assertNotNull(NeonWaveBottomNavView(nightCtx))
        assertNotNull(SpeedDialFabView(dayCtx))
        assertNotNull(SpeedDialFabView(nightCtx))

        // Key layouts inflate cleanly in Day mode
        val dayInflater = LayoutInflater.from(dayCtx)
        val layoutsToInflate = listOf(
            R.layout.activity_settings,
            R.layout.activity_onboarding,
            R.layout.item_bank_card,
            R.layout.dialog_pause_classes,
            R.layout.activity_assessment_details,
            R.layout.activity_work_order_details
        )
        for (layoutRes in layoutsToInflate) {
            assertNotNull("Failed to inflate layout $layoutRes in Day mode", dayInflater.inflate(layoutRes, null))
        }
    }

    private fun resolveSolidColor(drawable: android.graphics.drawable.Drawable?, fallback: Int): Int {
        return when (drawable) {
            is android.graphics.drawable.ColorDrawable -> drawable.color
            is android.graphics.drawable.GradientDrawable -> drawable.color?.defaultColor ?: fallback
            is android.graphics.drawable.RippleDrawable -> {
                if (drawable.numberOfLayers > 0) resolveSolidColor(drawable.getDrawable(0), fallback) else fallback
            }
            else -> fallback
        }
    }

    @Test
    fun theme10_resolvedPairContrastForAllV2018FixedScreensAndItems() {
        for (isNight in listOf(false, true)) {
            val modeLabel = if (isNight) "NIGHT" else "DAY"
            val ctx = contextForNight(isNight)
            ctx.setTheme(R.style.Theme_DuoRhythm)
            val inflater = LayoutInflater.from(ctx)
            val rootSurface = ContextCompat.getColor(ctx, R.color.surface_card_slate)

            fun assertPairContrast(desc: String, fg: Int, bg: Int, minRatio: Double = 4.5) {
                val ratio = contrastRatio(fg, bg)
                assertTrue(
                    "[$modeLabel] $desc contrast ${"%.2f".format(ratio)}:1 < $minRatio:1 (fg=#${Integer.toHexString(fg)}, bg=#${Integer.toHexString(bg)})",
                    ratio >= minRatio
                )
            }

            // 1. WalletBucketDetailActivity CURRENT BALANCE hero card
            val bucketView = inflater.inflate(R.layout.activity_wallet_bucket_detail, null)
            val heroCard = bucketView.findViewById<com.google.android.material.card.MaterialCardView>(R.id.cardBucketHeroBalance)
            val tvBal = bucketView.findViewById<android.widget.TextView>(R.id.tvBucketBalanceAmount)
            assertPairContrast("WalletBucket hero balance", tvBal.currentTextColor, heroCard.cardBackgroundColor.defaultColor)

            // 2. Client Deadline Alerts numeric input box
            val leadView = inflater.inflate(R.layout.dialog_custom_lead_time, null)
            val tilLead = leadView.findViewById<com.google.android.material.textfield.TextInputLayout>(R.id.tilLeadInput)
            val etLead = leadView.findViewById<android.widget.EditText>(R.id.etLeadInput)
            assertPairContrast("CustomLeadTime input", etLead.currentTextColor, tilLead.boxBackgroundColor)

            // 3. Settings Check Updates button & version badge
            val settingsView = inflater.inflate(R.layout.activity_settings, null)
            val btnCheckUpdates = settingsView.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnCheckUpdatesTop)
            val checkUpdatesBg = btnCheckUpdates.backgroundTintList?.defaultColor ?: rootSurface
            assertPairContrast("Settings Check Updates button", btnCheckUpdates.currentTextColor, checkUpdatesBg)
            val tvVersionBadge = settingsView.findViewById<android.widget.TextView>(R.id.tvCurrentVersionBadge)
            assertPairContrast("Settings version badge", tvVersionBadge.currentTextColor, resolveSolidColor(tvVersionBadge.background, rootSurface))

            // 4. Backup snapshot Restore button & AUTO badge
            val snapView = inflater.inflate(R.layout.item_backup_snapshot, null)
            val btnRestore = snapView.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnRestoreSnapshot)
            val restoreBg = btnRestore.backgroundTintList?.defaultColor ?: rootSurface
            assertPairContrast("Backup Restore button", btnRestore.currentTextColor, restoreBg)
            val tvSnapBadge = snapView.findViewById<android.widget.TextView>(R.id.tvSnapshotBadge)
            assertPairContrast("Backup AUTO badge", tvSnapBadge.currentTextColor, resolveSolidColor(tvSnapBadge.background, rootSurface))

            // 5. Contact group Call / WhatsApp / Telegram buttons
            val contactView = inflater.inflate(R.layout.item_contact_group, null)
            for (btnId in listOf(R.id.btnActionCall, R.id.btnActionWhatsApp, R.id.btnActionTelegram)) {
                val btn = contactView.findViewById<com.google.android.material.button.MaterialButton>(btnId)
                val bg = btn.backgroundTintList?.defaultColor ?: rootSurface
                assertPairContrast("Contact action $btnId", btn.currentTextColor, bg)
            }

            // 6. Portal Scheduled count badge
            val portalView = inflater.inflate(R.layout.fragment_portal, null)
            val tvSched = portalView.findViewById<android.widget.TextView>(R.id.tvScheduledCountBadge)
            assertPairContrast("Portal Scheduled badge", tvSched.currentTextColor, resolveSolidColor(tvSched.background, rootSurface))

            // 7. NextUpCard & NextUpClass chips
            val nextCard = inflater.inflate(R.layout.item_next_up_card, null)
            val chipStatus = nextCard.findViewById<android.widget.TextView>(R.id.chipStatus)
            assertPairContrast("NextUpCard chipStatus", chipStatus.currentTextColor, resolveSolidColor(chipStatus.background, rootSurface))
            val nextClass = inflater.inflate(R.layout.item_next_up_class, null)
            val badgeNextUp = nextClass.findViewById<android.widget.TextView>(R.id.badgeNextUpLabel)
            assertPairContrast("NextUpClass badgeNextUpLabel", badgeNextUp.currentTextColor, resolveSolidColor(badgeNextUp.background, rootSurface))

            // 8. Manage Categories icon tint stays white (#FFFFFF) on vivid category circles
            val act = Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity::class.java).apply {
                get().resources.configuration.uiMode = ctx.resources.configuration.uiMode
            }.create().get()
            act.setTheme(R.style.Theme_DuoRhythm)
            val catView = LayoutInflater.from(act).inflate(R.layout.item_manage_category, null)
            val ivCatIcon = catView.findViewById<android.widget.ImageView>(R.id.ivManageCategoryIcon)
            val catTint = androidx.core.widget.ImageViewCompat.getImageTintList(ivCatIcon)?.defaultColor
            assertEquals("[$modeLabel] Category circle icon tint must stay pure white", Color.WHITE, catTint)

            // 9. Active WorkspaceProfilesBottomSheet item row (repointed from deleted dialog_profile_switcher.xml)
            val profileItem = inflater.inflate(R.layout.item_workspace_profile, null)
            val btnSwitch = profileItem.findViewById<android.widget.TextView>(R.id.btnSwitchProfile)
            assertPairContrast("WorkspaceProfile SWITCH/ACTIVE pill", btnSwitch.currentTextColor, ContextCompat.getColor(ctx, R.color.accent_cyan_primary))
            val tvSlotTag = profileItem.findViewById<android.widget.TextView>(R.id.tvSlotTag)
            assertPairContrast("WorkspaceProfile SLOT tag", tvSlotTag.currentTextColor, ContextCompat.getColor(ctx, R.color.settings_panel_bg))
        }
    }

    @Test
    fun theme11_v2019ExportsBrandBadgesBackupButtonsAndNoTestNotifButton() {
        // 1. Export palette adapts cleanly between Light and Dark
        val lightPal = com.duorhythm.app.util.ScheduleExportHelper.resolveExportPalette(isNight = false)
        assertTrue("Light export canvas luminance must be > 0.85", relativeLuminance(lightPal.canvasBg) > 0.85)
        assertTrue("Light export primary text contrast >= 4.5", contrastRatio(lightPal.primaryText, lightPal.cardBg) >= 4.5)
        assertTrue("Light export secondary text contrast >= 4.5", contrastRatio(lightPal.secondaryText, lightPal.cardBg) >= 4.5)
        assertTrue("Light export timetable accent contrast >= 4.5", contrastRatio(lightPal.timetableAccent, lightPal.canvasBg) >= 4.5)
        assertTrue("Light export exams accent contrast >= 4.5", contrastRatio(lightPal.examsAccent, lightPal.canvasBg) >= 4.5)

        val darkPal = com.duorhythm.app.util.ScheduleExportHelper.resolveExportPalette(isNight = true)
        assertTrue("Dark export canvas luminance must be < 0.05", relativeLuminance(darkPal.canvasBg) < 0.05)
        assertTrue("Dark export primary text contrast >= 4.5", contrastRatio(darkPal.primaryText, darkPal.cardBg) >= 4.5)
        assertTrue("Dark export secondary text contrast >= 4.5", contrastRatio(darkPal.secondaryText, darkPal.cardBg) >= 4.5)

        // 2. Test Morning Notification button removed from Settings layout XML
        val layoutDir = listOf(File("src/main/res/layout"), File("app/src/main/res/layout")).first { it.exists() }
        val settingsXml = File(layoutDir, "activity_settings.xml").readText()
        assertFalse("btnTestNotificationNow must be removed", settingsXml.contains("btnTestNotificationNow"))
        assertFalse("Test Morning Notification label must be removed", settingsXml.contains("Test Morning Notification"))

        // 3. Backup/Restore buttons concise, Title Case, single-line, textStart icon gravity
        val dayCtx = contextForNight(isNight = false)
        dayCtx.setTheme(R.style.Theme_DuoRhythm)
        val dayInflater = LayoutInflater.from(dayCtx)
        val settingsView = dayInflater.inflate(R.layout.activity_settings, null)
        for (btnId in listOf(R.id.btnCreateBackup, R.id.btnImportBackup)) {
            val btn = settingsView.findViewById<com.google.android.material.button.MaterialButton>(btnId)
            val label = btn.text.toString()
            assertTrue("Button $btnId label '$label' must be <= 14 chars", label.length <= 14)
            assertTrue("Button $btnId label '$label' must not be ALL-CAPS", label != label.uppercase())
            assertEquals("Button $btnId maxLines must be 1", 1, btn.maxLines)
            assertEquals(
                "Button $btnId iconGravity must be ICON_GRAVITY_TEXT_START",
                com.google.android.material.button.MaterialButton.ICON_GRAVITY_TEXT_START,
                btn.iconGravity
            )
        }

        // 4. Header & About brand logos sit on dark badge (< 0.05 lum) with no washout tint
        val mainAct = Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity::class.java).create().get()
        mainAct.setTheme(R.style.Theme_DuoRhythm)
        val mainRoot = LayoutInflater.from(mainAct).inflate(R.layout.activity_main, null)
        val headerLogo = mainRoot.findViewById<android.widget.ImageView>(R.id.ivAppLogo)
        val headerBadgeColor = resolveSolidColor(headerLogo.background, Color.WHITE)
        assertTrue("Header logo badge must be dark (< 0.05 lum)", relativeLuminance(headerBadgeColor) < 0.05)
        assertEquals("Header logo must have no washout tint", null, androidx.core.widget.ImageViewCompat.getImageTintList(headerLogo))

        val aboutRoot = LayoutInflater.from(mainAct).inflate(R.layout.dialog_about_duorhythm, null)
        val aboutLogo = aboutRoot.findViewById<android.widget.ImageView>(R.id.ivAboutLogo)
        val aboutBadgeColor = resolveSolidColor(aboutLogo.background, Color.WHITE)
        assertTrue("About logo badge must be dark (< 0.05 lum)", relativeLuminance(aboutBadgeColor) < 0.05)
        assertEquals("About logo must have no washout tint", null, androidx.core.widget.ImageViewCompat.getImageTintList(aboutLogo))

        // 5. Export preview frames follow theme surface & weekday chip checkedIconTint matches on_primary
        val schedSheet = dayInflater.inflate(R.layout.bottom_sheet_export_schedule, null)
        val schedPreview = schedSheet.findViewById<com.google.android.material.card.MaterialCardView>(R.id.cardSchedulePreview)
        assertEquals(ContextCompat.getColor(dayCtx, R.color.surface_card_elevated), schedPreview.cardBackgroundColor.defaultColor)
        val chipSun = schedSheet.findViewById<com.google.android.material.chip.Chip>(R.id.chipSun)
        assertEquals(ContextCompat.getColor(dayCtx, R.color.on_primary), chipSun.checkedIconTint?.defaultColor)

        val examSheet = dayInflater.inflate(R.layout.bottom_sheet_export_assessments, null)
        val examPreview = examSheet.findViewById<com.google.android.material.card.MaterialCardView>(R.id.cardExamsPreview)
        assertEquals(ContextCompat.getColor(dayCtx, R.color.surface_card_elevated), examPreview.cardBackgroundColor.defaultColor)
    }

    @Test
    fun theme12_onboardingPagesAndAutoUpdatePromptDayNightContrast() {
        val onboardingLayouts = listOf(
            R.layout.item_onboarding_welcome,
            R.layout.item_onboarding_features,
            R.layout.item_onboarding_permissions,
            R.layout.item_onboarding_profile,
            R.layout.item_onboarding_launch
        )

        for (isNight in listOf(false, true)) {
            val modeLabel = if (isNight) "NIGHT" else "DAY"
            val ctx = contextForNight(isNight)
            ctx.setTheme(R.style.Theme_DuoRhythm)
            val inflater = LayoutInflater.from(ctx)
            val expectedOnPrimary = ContextCompat.getColor(ctx, R.color.on_primary)

            // Inflate all 5 onboarding pages cleanly with no exceptions
            onboardingLayouts.forEach { layoutId ->
                val v = inflater.inflate(layoutId, null)
                assertNotNull("[$modeLabel] Onboarding layout $layoutId failed to inflate", v)
            }

            // Welcome page brand logo sits on dark badge (< 0.05 lum) with no washout tint
            val welcome = inflater.inflate(R.layout.item_onboarding_welcome, null)
            var foundWelcomeBadge = false
            fun scanWelcome(v: android.view.View) {
                if (v is android.widget.FrameLayout && v.background != null && v.childCount == 1 && v.getChildAt(0) is android.widget.ImageView) {
                    val img = v.getChildAt(0) as android.widget.ImageView
                    val badgeColor = resolveSolidColor(v.background, Color.WHITE)
                    assertTrue("[$modeLabel] Welcome logo badge must be dark (< 0.05 lum)", relativeLuminance(badgeColor) < 0.05)
                    assertEquals("[$modeLabel] Welcome logo must have no washout tint", null, androidx.core.widget.ImageViewCompat.getImageTintList(img))
                    foundWelcomeBadge = true
                }
                if (v is android.view.ViewGroup) {
                    for (i in 0 until v.childCount) scanWelcome(v.getChildAt(i))
                }
            }
            scanWelcome(welcome)
            assertTrue("[$modeLabel] Welcome logo badge not found", foundWelcomeBadge)

            // Profile page avatar edit badge icon tint MUST equal on_primary (never text_primary_white)
            // Use AppCompatActivity with matching defaultNightMode so AppCompatImageView resolves Day/Night app:tint.
            val prevNightMode = AppCompatDelegate.getDefaultNightMode()
            val editIconTint: Int?
            try {
                AppCompatDelegate.setDefaultNightMode(
                    if (isNight) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO
                )
                val act = Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity::class.java).create().get()
                act.setTheme(R.style.Theme_DuoRhythm)
                val profilePage = LayoutInflater.from(act).inflate(R.layout.item_onboarding_profile, null)
                val avatarContainer = profilePage.findViewById<android.view.ViewGroup>(R.id.containerOnboardingAvatar)
                var foundTint: Int? = null
                for (i in 0 until avatarContainer.childCount) {
                    val child = avatarContainer.getChildAt(i)
                    if (child is android.widget.FrameLayout && child.childCount > 0) {
                        val icon = child.getChildAt(0) as? android.widget.ImageView
                        if (icon != null) {
                            foundTint = androidx.core.widget.ImageViewCompat.getImageTintList(icon)?.defaultColor
                        }
                    }
                }
                editIconTint = foundTint
            } finally {
                AppCompatDelegate.setDefaultNightMode(prevNightMode)
            }
            assertEquals("[$modeLabel] Onboarding avatar edit icon tint must equal on_primary", expectedOnPrimary, editIconTint)
            val primaryColor = ContextCompat.getColor(ctx, R.color.primary)
            assertTrue(
                "[$modeLabel] Onboarding avatar edit icon contrast on primary must be >= 4.5:1",
                contrastRatio(expectedOnPrimary, primaryColor) >= 4.5
            )

            // Auto-update prompt pill contrast (stable & beta) + checkbox tint
            val autoDlg = inflater.inflate(R.layout.dialog_auto_stable_update, null)
            val tvPill = autoDlg.findViewById<android.widget.TextView>(R.id.tvAutoUpdateVersionPill)
            val cyanBg = resolveSolidColor(tvPill.background, ContextCompat.getColor(ctx, R.color.surface_card_slate))
            assertTrue(
                "[$modeLabel] Auto-update stable pill contrast >= 4.5:1",
                contrastRatio(ContextCompat.getColor(ctx, R.color.accent_cyan_primary), cyanBg) >= 4.5
            )
            val amberBg = resolveSolidColor(ContextCompat.getDrawable(ctx, R.drawable.bg_status_pill_amber), ContextCompat.getColor(ctx, R.color.surface_card_slate))
            assertTrue(
                "[$modeLabel] Auto-update beta pill contrast >= 4.5:1",
                contrastRatio(ContextCompat.getColor(ctx, R.color.accent_amber_exam), amberBg) >= 4.5
            )
        }

        // Guard against regressions in UpdateManager.handleAutoStablePrompt hardcoded colors & static Settings label
        val srcRoot = listOf(File("src/main"), File("app/src/main")).first { it.exists() }
        val updateMgr = File(srcRoot, "java/com/duorhythm/app/util/UpdateManager.kt").readText()
        val promptBlock = updateMgr.substringAfter("private fun handleAutoStablePrompt").substringBefore("private val TRUSTED_DOWNLOAD_HOSTS")
        assertFalse("handleAutoStablePrompt must not hardcode #FCD34D", promptBlock.contains("#FCD34D"))
        assertFalse("handleAutoStablePrompt must not hardcode #38BDF8", promptBlock.contains("#38BDF8"))

        val autoXml = File(srcRoot, "res/layout/dialog_auto_stable_update.xml").readText()
        assertFalse("dialog_auto_stable_update.xml must not hardcode buttonTint=\"#38BDF8\"", autoXml.contains("buttonTint=\"#38BDF8\""))

        val settingsXml = File(srcRoot, "res/layout/activity_settings.xml").readText()
        assertTrue("Settings XML default subtitle should be Follow System", settingsXml.contains("android:text=\"Follow System\""))
    }
}
