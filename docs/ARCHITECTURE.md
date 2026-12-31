# DuoRhythm Architecture & Contributor Guide

This document describes DuoRhythm's package structure, upgrade-safety boundaries, theming rules, and verification workflow (`minSdk 24`, `targetSdk 34`, `compileSdk 36`).

---

## 1. Repository Layout

```text
DuoRhythm/
├── app/
│   ├── build.gradle                     # applicationId, signing, versionCode/Name, R8
│   ├── proguard-rules.pro               # Keep rules for models, entities, custom views, workers
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml      # Activities, Receivers, Service, FileProvider, Widgets
│       │   ├── assets/changelog.json    # Offline What's New highlights (keys without "v" prefix)
│       │   ├── java/
│       │   │   ├── com/duorhythm/app/   # Primary application package tree
│       │   │   └── database/            # Legacy Room DAOs & entities (kept for DB compatibility)
│       │   └── res/
│       │       ├── color/               # Stateful ColorStateList selectors
│       │       ├── drawable/            # Day/semantic vector icons & shape drawables
│       │       ├── drawable-night/      # Dark-specific overrides preserving Obsidian aesthetics
│       │       ├── layout/              # XML screens, dialogs, bottom sheets, item rows, widgets
│       │       ├── values/              # Light Mode semantic tokens & themes
│       │       └── values-night/        # Dark Mode semantic tokens & themes
│       └── test/java/com/duorhythm/app/ # Robolectric JVM test suites
├── art/                                 # App icon source artwork for README
├── docs/ARCHITECTURE.md                 # This guide
├── screenshots/                         # README walkthrough images
├── scripts/duorhythm_gatekeeper.py      # Static structural, contrast, and theme scanner
├── verify_and_build.sh                  # Convenience local gatekeeper + test + debug build script
├── gradlew                              # Gradle wrapper (keep intact)
├── LICENSE                              # Proprietary Software License (All Rights Reserved)
└── README.md                            # Project overview & install instructions
```

---

## 2. Package Map (`app/src/main/java/`)

| Package | Files / Scope | Responsibility |
|---|---|---|
| `com.duorhythm.app` | `DuoRhythmApp.kt`, `MainActivity.kt`, `AppCrashHandler.kt` | Application bootstrap, legacy storage migration, main 5-tab shell, crash capture |
| `automation/` | `EffectiveScheduleResolver`, `FinancialExpenseParser`, `SmartAutomationManager` | Unified break/exam/holiday schedule rules, notification expense parsing, DND checks |
| `data/local/db/` | `AppDatabase`, `DatabaseHelper`, `DatabaseMaintenanceWorker`, `EntityMappers` | SQLite/Room persistence, profile isolation, transactions, maintenance |
| `data/local/entity/` | `AssessmentEntity`, `CategoryEntity` (alias), `ClassEntity` | Local entity wrappers |
| `data/local/pref/` | `ThemeManager`, `ProfileManager`, `UserProfileManager`, `AppPreferences`, `AppSettings` | Theme mode persistence, active profile state, avatar storage |
| `data/model/` | `Models.kt`, `TransactionCategoryItem.kt` | Shared domain models (kept in R8) |
| `data/repository/` | `DataBackupHelper`, `ProfileRepository`, `TaskRepository`, `TimetableRepository`, `CourseRepository`, `SubscriptionRepository`, `BackupService`, `CurrencyService` | Reactive Flows, backup/restore serialization, currency utilities |
| `receiver/` | 20 `BroadcastReceiver`s (`BootReceiver`, `ClassAlarmReceiver`, `DailyBriefingAlarmReceiver`, etc.) | Alarm triggers, boot resync, timezone safeguards, notification actions |
| `scheduler/` | 8 `*Scheduler` / `AlarmSyncManager` helpers | Exact alarm arming/canceling for briefings, classes, exams, tasks, orders, bills, dues |
| `security/` | `DuoRhythmSecurityManager`, `BiometricAuthHelper`, `BiometricHelper` | Salted credential hashing, lock state, BiometricPrompt |
| `service/` | `FinancialNotificationListenerService`, `ReminderManager` | Banking/MFS notification listener & reminder coordination |
| `ui/` | Feature subpackages: `assessments`, `common`, `courses`, `crash`, `custom`, `dialogs`, `focus`, `history`, `home`, `main`, `onboarding`, `portal`, `profile`, `schedule`, `settings`, `splash`, `tasks`, `tools`, `views`, `wallet`, `widget`, `work` | Screens, dialogs, adapters, ViewModels, and custom `View`s |
| `util/` | `UpdateManager`, `ScheduleExportHelper`, `BackupSnapshotHelper`, `NotificationHelper`, `DuoMotionHelper`, `SmoothGapCollapseAnimator`, etc. | Dual-channel updater, PNG export engine, notifications, motion helpers |
| `widget/` | `AcademicHubWidget`, `ExamCountdownWidget`, `TimetableGlanceWidget`, `ScheduleWidgetProvider`, `WidgetSyncHelper` | Home screen `AppWidgetProvider`s and broadcast sync |
| `worker/` | `AutoBackupWorker`, `LocalBackupWorker`, `SubscriptionRenewalWorker` | Background `WorkManager` tasks |
| `database/dao/` & `database/entities/` | 15 DAOs, 10 Entities | Legacy Room DAO/entity root (kept for R8 and DB compatibility) |

---

## 3. `DO NOT MOVE` Upgrade-Safety Boundaries

Moving or renaming any of the following breaks existing user upgrades, launcher shortcuts, scheduled `PendingIntent`s, pinned widgets, or XML inflation under R8:

1. **Manifest Activities & Aliases:** `MainActivity`, `ui.main.MainActivity` (`<activity-alias>`), `ui.splash.SplashActivity`, `ui.onboarding.OnboardingActivity`, `ui.settings.SettingsActivity`, `ui.focus.FocusSuiteActivity`, `ui.focus.DndRulesActivity`, `ui.portal.StudentSubjectDetailActivity`, `ui.portal.AssessmentDetailsActivity`, `ui.portal.WorkOrderDetailsActivity`, `ui.profile.ProfileActivity`, `ui.wallet.WalletBucketDetailActivity`, `ui.widget.WidgetConfigActivity`, `ui.crash.CrashActivity`.
2. **All `BroadcastReceiver`s** in `receiver/` (referenced by `AndroidManifest.xml` and existing OS alarms).
3. **`service.FinancialNotificationListenerService`** (bound by Android OS notification listener settings).
4. **All `AppWidgetProvider`s** in `widget/` (pinned on user home screens).
5. **All XML-referenced custom `View`s** in `ui.common`, `ui.custom`, `ui.home`, `ui.profile`, and `ui.views` (covered by package keep rules in `app/proguard-rules.pro`).
6. **Signing & wrapper files:** Never commit or delete `keystore.properties`, `*.jks`, `*.enc`, or `gradlew`.
7. **Dynamic icon vectors:** Never delete `res/drawable/ic_*.xml` without checking `AppIconRegistry.kt` first.

---

## 4. Light / Dark / System Theming Rules

- **Default Theme:** `ThemeManager.getSavedThemeMode(context)` defaults unset `app_theme_mode` to `THEME_SYSTEM` (`MODE_NIGHT_FOLLOW_SYSTEM`), while preserving any explicitly saved `"light"` or `"dark"` preference (and safely reading legacy `Int` prefs).
- **Exact Token Parity:** Every color key in `res/values/colors.xml` (Light) MUST exist in `res/values-night/colors.xml` (Dark).
- **Semantic Foreground Rules:**
  - Use `@color/on_primary` (`#FFFFFF` Day / `#0A0B0E` Night) for text or icons sitting on solid `@color/primary`, `@color/accent_cyan_primary`, or `@color/accent_emerald_work` fills — **never** `@color/text_primary_white` (which flips dark `#0F172A` in Light Mode).
  - Use `@color/white` (`#FFFFFF`) only on intentionally vivid saturated category circles or allowlisted dark surfaces (`<!-- theme-ignore: reason -->`).
  - Keep **Home Widgets** (`widget_*.xml`, `bg_widget_*`, `bg_card_dark_elevated.xml`), **`CrashActivity.kt`**, and **`bg_bank_card_*`** intentionally **Dark-OLED** with explicit light text (`#FFFFFF` / `#CBD5E1`).
  - Keep brand launcher badges (`bg_brand_logo_dark.xml`, `bg_brand_logo_squircle_dark.xml`) dark `#090D16` behind `ic_app_logo.xml` with no washout `app:tint`.
- **System Bars:** Call `ThemeManager.applySystemBarAppearance(activity, transparentBars)` on every non-crash Activity (`true` for edge-to-edge `MainActivity` and `OnboardingActivity`; `false` for opaque-bar Activities).
- **Min SDK 24 Hygiene:** Avoid `BlurMaskFilter`, `RenderEffect`, or concave `Outline.setConvexPath`; always scale Kotlin `setPadding` / `LayoutParams` pixel sizes by `resources.displayMetrics.density`.

---

## 5. Verification & Build Workflow

Run these checks before cutting any release:

```bash
# 1. Static structural, parity, contrast, raw-px, and crash-risk gatekeeper
python3 scripts/duorhythm_gatekeeper.py

# 2. Full Robolectric JVM audit suite + signed minified release APK
./gradlew testDebugUnitTest assembleRelease
```

Release notes in `app/src/main/assets/changelog.json` use keys **without** a `"v"` prefix (e.g., `"3.0.0"`), `\n`-separated bullets prefixed with `• `, and user-facing phrasing (avoid internal class/test/build identifiers stripped by `UpdateManager.condenseUserChangelog`).

---

## 6. Deferred `v3.1` Consolidation Candidates

Intentionally deferred beyond `v3.0.0` to keep the stable release low-risk:

- **Dual entity/DAO roots:** Consolidate `database/{dao,entities}/` and `data/local/entity/` (including the duplicate `AssessmentEntity.kt` files and `CategoryEntity` alias) with full DB migration and R8 tests.
- **Legacy root/wrapper cleanup:** Evaluate `AppCrashHandler.kt` move to `util/`, `util/ProfileManager.kt` alias, `ui/portal/AddAssessmentDialogFragment.kt` alias, and `ui/focus/PomodoroDialog.kt` vs `ui/tools/PomodoroDialog.kt`.
- **Larger unreferenced `.kt` audit:** Verify dynamic/extension usage before removing candidates flagged in pre-`v3.0.0` analysis (`ui/work/WorkPortalFragment.kt`, `data/local/db/EntityMappers.kt`, `util/ViewExtensions.kt`, `util/PreferencesManager.kt`, `ui/home/{DailyScheduleCarouselAdapter,NextUpCardAdapter,SparklineTrendView}.kt`, `ui/portal/ExamsViewModel.kt`, `ui/profile/{EditProfileDialog,WorkspaceProfilesAdapter}.kt`, `ui/schedule/AttendanceAdapter.kt`, `ui/tools/{CalendarAdapter,CalendarFragment,NotesAdapter}.kt`, `ui/wallet/{AccountPresetManager,AddCategoryDialogFragment,CardsAdapter,CategoryExpenseAdapter,CreateAccountDialogFragment,ExpensePieChartView,SubscriptionViewModel}.kt`, `database/dao/TransactionDao.kt`).
- **Test-only legacy XML layouts:** Repoint `DuoRhythmFullAppAuditTest` off `dialog_create_subject.xml` and `OnboardingFlowAuditTest` off `layout_home_header.xml` so both layouts can be safely deleted.
