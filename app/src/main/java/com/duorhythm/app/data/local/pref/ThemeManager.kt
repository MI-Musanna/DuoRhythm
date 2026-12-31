package com.duorhythm.app.data.local.pref

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.view.WindowManager
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.duorhythm.app.R

object ThemeManager {
    const val PREFS_NAME = "duorhythm_prefs"
    const val KEY_THEME_MODE = "app_theme_mode"

    const val THEME_SYSTEM = "system"
    const val THEME_LIGHT = "light"
    const val THEME_DARK = "dark"

    /**
     * Reads the persisted theme preference from SharedPreferences.
     * Defaults safely to THEME_SYSTEM ("Follow System") when unset so fresh installs and default
     * users match their device's Light/Dark theme, while preserving any explicitly saved preference.
     * Supports String ("dark", "light", "system", etc.) or legacy Int (AppCompatDelegate constants)
     * without throwing ClassCastException.
     */
    fun getSavedThemeMode(context: Context): String {
        return try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val raw = try {
                prefs.getString(KEY_THEME_MODE, null)
            } catch (_: ClassCastException) {
                try {
                    when (prefs.getInt(KEY_THEME_MODE, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)) {
                        AppCompatDelegate.MODE_NIGHT_NO -> THEME_LIGHT
                        AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM -> THEME_SYSTEM
                        AppCompatDelegate.MODE_NIGHT_YES -> THEME_DARK
                        else -> THEME_SYSTEM
                    }
                } catch (_: Exception) {
                    null
                }
            } catch (_: Exception) {
                null
            }

            when (raw?.lowercase()?.trim()) {
                THEME_DARK, "night", "mode_night_yes", "2" -> THEME_DARK
                THEME_LIGHT, "day", "mode_night_no", "1" -> THEME_LIGHT
                THEME_SYSTEM, "system_default", "follow_system", "mode_night_follow_system", "-1" -> THEME_SYSTEM
                else -> THEME_SYSTEM
            }
        } catch (_: Throwable) {
            THEME_SYSTEM
        }
    }

    /**
     * Maps theme mode string to AppCompatDelegate night mode constant.
     */
    fun getNightMode(themeMode: String): Int {
        return when (themeMode.lowercase().trim()) {
            THEME_DARK, "night", "mode_night_yes", "2" -> AppCompatDelegate.MODE_NIGHT_YES
            THEME_LIGHT, "day", "mode_night_no", "1" -> AppCompatDelegate.MODE_NIGHT_NO
            THEME_SYSTEM, "system_default", "follow_system", "mode_night_follow_system", "-1" ->
                AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
    }

    /**
     * Resolves the persisted theme preference directly to an AppCompatDelegate night mode constant.
     */
    fun getNightMode(context: Context): Int {
        return getNightMode(getSavedThemeMode(context))
    }

    /**
     * Returns a user-facing label for the given theme mode.
     */
    fun getThemeDisplayLabel(themeMode: String): String {
        return when (themeMode.lowercase().trim()) {
            THEME_LIGHT -> "Light Mode"
            THEME_DARK -> "Dark Mode"
            else -> "Follow System"
        }
    }

    /**
     * Sets and persists the theme mode and applies it via AppCompatDelegate only when changed
     * (prevents redundant double recreate() cycles).
     */
    fun setThemeMode(context: Context, themeMode: String) {
        val normalizedMode = when (themeMode.lowercase().trim()) {
            THEME_DARK, "night", "mode_night_yes", "2" -> THEME_DARK
            THEME_LIGHT, "day", "mode_night_no", "1" -> THEME_LIGHT
            THEME_SYSTEM, "system_default", "follow_system", "mode_night_follow_system", "-1" -> THEME_SYSTEM
            else -> THEME_SYSTEM
        }

        try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().putString(KEY_THEME_MODE, normalizedMode).apply()
        } catch (_: Throwable) {}

        val nightMode = getNightMode(normalizedMode)
        if (AppCompatDelegate.getDefaultNightMode() != nightMode) {
            AppCompatDelegate.setDefaultNightMode(nightMode)
        }
    }

    /**
     * Overload for setting theme mode using AppCompatDelegate integer constants.
     */
    fun setThemeMode(context: Context, nightMode: Int) {
        val mode = when (nightMode) {
            AppCompatDelegate.MODE_NIGHT_YES -> THEME_DARK
            AppCompatDelegate.MODE_NIGHT_NO -> THEME_LIGHT
            AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM -> THEME_SYSTEM
            else -> THEME_SYSTEM
        }
        setThemeMode(context, mode)
    }

    /**
     * Returns true when the given context's current configuration is in Night mode.
     */
    fun isNightActive(context: Context): Boolean {
        val nightMask = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return nightMask == Configuration.UI_MODE_NIGHT_YES
    }

    /**
     * Applies dynamic status/navigation bar colors and icon contrast for the active Day/Night theme.
     * Uses WindowInsetsControllerCompat (no deprecated systemUiVisibility flags).
     */
    fun applySystemBarAppearance(activity: Activity, transparentBars: Boolean = false) {
        val window = activity.window ?: return
        val isNight = isNightActive(activity)

        if (transparentBars) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isStatusBarContrastEnforced = false
                window.isNavigationBarContrastEnforced = false
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                window.statusBarColor = Color.TRANSPARENT
                window.navigationBarColor = Color.TRANSPARENT
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            val dockColor = ContextCompat.getColor(activity, R.color.surface_dock)
            window.statusBarColor = dockColor
            window.navigationBarColor = dockColor
        }

        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !isNight
            isAppearanceLightNavigationBars = !isNight
        }
    }

    /**
     * Called in Application.onCreate() to read persisted theme preference and apply night mode
     * before windows inflate to avoid theme flash / blinking on cold start.
     */
    fun applySavedTheme(context: Context) {
        try {
            val nightMode = getNightMode(context)
            AppCompatDelegate.setDefaultNightMode(nightMode)
        } catch (_: Throwable) {}
    }
}
