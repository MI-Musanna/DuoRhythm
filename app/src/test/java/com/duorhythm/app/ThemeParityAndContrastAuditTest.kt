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
            lines.forEachIndexed { idx, line ->
                if (line.contains("theme-ignore:")) return@forEachIndexed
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
    fun theme06_themeManagerDefaultsToDarkAndReadsStringOrLegacyIntSafely() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences(ThemeManager.PREFS_NAME, Context.MODE_PRIVATE)

        // Unset preference defaults safely to THEME_DARK
        prefs.edit().clear().commit()
        assertEquals(ThemeManager.THEME_DARK, ThemeManager.getSavedThemeMode(ctx))
        assertEquals(AppCompatDelegate.MODE_NIGHT_YES, ThemeManager.getNightMode(ctx))

        // String values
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

        prefs.edit().putString(ThemeManager.KEY_THEME_MODE, ThemeManager.THEME_SYSTEM).commit()
        ThemeManager.applySavedTheme(ctx)
        assertEquals(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM, AppCompatDelegate.getDefaultNightMode())

        // Reset back to dark default
        ThemeManager.setThemeMode(ctx, ThemeManager.THEME_DARK)
        assertEquals(AppCompatDelegate.MODE_NIGHT_YES, AppCompatDelegate.getDefaultNightMode())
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
}
