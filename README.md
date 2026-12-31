<div align="center">

<img src="art/app_icon.png" width="100" height="100" alt="DuoRhythm" style="border-radius: 22px;">

# DuoRhythm
**Local-First Financial Ledger, Academic Companion & Work Operations Suite**

[![Stable Release](https://img.shields.io/github/v/release/MI-Musanna/DuoRhythm?color=0369A1&label=Release&style=flat-square)](https://github.com/MI-Musanna/DuoRhythm/releases/latest)
[![Platform](https://img.shields.io/badge/Platform-Android_7.0+_(API_24)-047857?style=flat-square)](https://github.com/MI-Musanna/DuoRhythm)
[![Stack](https://img.shields.io/badge/Stack-Kotlin_%7C_SQLite%2FRoom_%7C_MVVM-6366F1?style=flat-square)](https://github.com/MI-Musanna/DuoRhythm)
[![License](https://img.shields.io/badge/License-Proprietary-B45309?style=flat-square)](LICENSE)

An offline-first, zero-telemetry Android suite built for students and independent builders who want strict personal accounting, intelligent timetable automation, and focused execution in one place.

<p align="center">
  <a href="https://github.com/MI-Musanna/DuoRhythm/releases/latest">
    <img src="https://img.shields.io/badge/Download_Latest_APK-GitHub_Releases-0369A1?style=for-the-badge&logo=android&logoColor=white" alt="Download Latest APK" />
  </a>
  <a href="https://rookieenough.github.io/Orion-Data/redirect.html?id=duorhythm">
    <img src="https://raw.githubusercontent.com/RookieEnough/Orion-Store/refs/heads/main/assets/orion-badge.png" height="28" alt="Get it on Orion Store" />
  </a>
  <a href="https://github.com/MI-Musanna/DuoRhythm/issues">
    <img src="https://img.shields.io/badge/Issue_Tracker-Report_Bug-EA580C?style=for-the-badge&logo=github&logoColor=white" alt="Issue Tracker" />
  </a>
</p>

</div>

---

## 📱 Interface Walkthrough

> Screenshots below show the current `v2.x` interface and will be refreshed for `v3.0.0` Stable (Light & Dark modes).

<div align="center">

| Home & Quick Brief | Wallet & Multi-Bucket | Task & Goal |
| :---: | :---: | :---: |
| <img src="screenshots/home.png" width="230"/> | <img src="screenshots/wallet.png" width="230"/> | <img src="screenshots/task.png" width="230"/> |

| Academic Portal | Weekly Routine | Client Orders & Profiles |
| :---: | :---: | :---: |
| <img src="screenshots/portal.png" width="230"/> | <img src="screenshots/schedule.png" width="230"/> | <img src="screenshots/project.png" width="230"/> |

</div>

---

## ⚡ Key Features

- **Dual Student & Work Modes:** Switch seamlessly between academic coursework (classes, exams, credits, attendance, directory) and freelance client operations (orders, billing terms, deadlines) with coordinated Sky-Blue (Student) and Emerald (Work) accents.
- **Adaptive Light, Dark & System Themes:** Defaults to **Follow System** to match your device theme automatically across Splash, 5-page Onboarding, main screens, dialogs, and bottom sheets — with manual override in Settings (**Follow System / Light Mode / Dark Mode**).
- **Theme-Aware Timetable & Assessment Exports:** Export weekly routines and exam cards as clean PNGs that automatically render on crisp white in Light Mode and Dark-OLED in Dark Mode.
- **Multi-Bucket Financial Ledger:** Isolated cash, bank, and mobile accounts with running balance trails, categorized transactions, dues/debts tracking, recurring bills, and cash-flow analytics.
- **Intelligent Timetable, Breaks & DND Guard:** Exact-alarm lecture alerts, Morning & Evening Daily Briefings, 1-tap Vacation / Exam Week / Skip Day pauses, and consecutive-class silent mode lookahead.
- **Home Screen Widgets:** Three Dark-OLED launcher widgets — **Academic Hub (4×2)**, **Next Class Glance (2×1)**, and **Exam Countdown (2×1)** — synced automatically on database and profile updates.
- **5-Page Guided Onboarding:** First-run setup covering Welcome, Features, live Permission Checks, Profile Setup (with backup restore), and Developer Info / Bug Reporting.
- **Local-First Privacy & Backup/Restore:** Zero telemetry, 3-slot isolated workspace profiles with biometric unlock and salted password hashing, plus automatic & manual JSON backups with retention pruning.

---

## 🧭 Project Structure

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for the full package map, **DO NOT MOVE** Manifest/XML safety boundaries, Light/Dark semantic token rules, and build/verification commands.

| Path | Responsibility |
|---|---|
| `app/src/main/java/com/duorhythm/app/` | Main Android app: `automation/`, `data/`, `receiver/`, `scheduler/`, `security/`, `service/`, `ui/`, `util/`, `widget/`, `worker/` |
| `app/src/main/java/database/` | Legacy Room DAO/entity package retained for upgrade compatibility |
| `app/src/main/res/` | Layouts, Day/Night color tokens (`values/`, `values-night/`), semantic & Night drawables |
| `app/src/main/assets/changelog.json` | In-app What's New release highlights |
| `app/src/test/java/com/duorhythm/app/` | Robolectric JVM unit & theme-contrast audit test suites |
| `scripts/duorhythm_gatekeeper.py` | Static structural, theme-parity, contrast, and crash-risk scanner |

---

## 📜 Release Notes & Updates

Version history is maintained on [GitHub Releases](https://github.com/MI-Musanna/DuoRhythm/releases) and inside the app via `app/src/main/assets/changelog.json`. The in-app updater supports both **Official Stable** and **Beta Preview** channels using GitHub's zero-rate-limit CDN feeds.

---

## 📥 Installation

1. Download the latest APK from [GitHub Releases](https://github.com/MI-Musanna/DuoRhythm/releases/latest).
2. Install on **Android 7.0 (API 24)** or higher.
3. Grant notification, exact alarm, DND, or media permissions as needed during onboarding or in Settings.

---

## 📄 License & Copyright

Copyright (c) 2026 **Mahdi Islam Musanna (MI-Musanna)**. **All Rights Reserved.**  
This project is distributed under a **Proprietary Software License** — see [LICENSE](LICENSE) for full permitted and prohibited uses. Unauthorized copying, modification, redistribution, or derivative publishing is prohibited without prior written permission.
