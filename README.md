<div align="center">

<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher_round.webp" width="96" height="96" alt="To-Do: Task List & Reminder icon" />

# To-Do: Task List & Reminder

**An offline, privacy-first task manager and reminder app for Android — crafted with Material Design 3.**

[![Latest Release](https://img.shields.io/github/v/release/jwtiyar/To-Do-List?style=for-the-badge&color=2952CC&label=Release)](https://github.com/jwtiyar/To-Do-List/releases/latest)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-3B82F6?style=for-the-badge)](LICENSE)
[![Android API](https://img.shields.io/badge/API-26%2B-22C55E?style=for-the-badge&logo=android&logoColor=white)](https://android-arsenal.com/api?level=26)
[![Target SDK](https://img.shields.io/badge/Target%20SDK-36-7C3AED?style=for-the-badge)](https://developer.android.com/about/versions/16)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org)

<p>
  <a href="https://play.google.com/store/apps/details?id=io.github.jwtiyar.simplertask">
    <img src="https://play.google.com/intl/en_us/badges/static/images/badges/en_badge_web_generic.png" alt="Get it on Google Play" height="64" />
  </a>
</p>

[Screenshots](#screenshots) •
[Features](#features) •
[Download](#download) •
[Tech Stack](#tech-stack) •
[Build](#build) •
[Privacy Policy](PRIVACY_POLICY.md)

</div>

---

## Screenshots

<div align="center">
<table>
  <tr>
    <td align="center">
      <img src="docs/screenshots/home-light.png" width="230" alt="Today dashboard in Light mode" />
      <br />
      <sub><b>Today Dashboard (Light)</b></sub>
    </td>
    <td align="center">
      <img src="docs/screenshots/home-dark.png" width="230" alt="Today dashboard in Dark mode" />
      <br />
      <sub><b>Today Dashboard (Dark)</b></sub>
    </td>
    <td align="center">
      <img src="docs/screenshots/task-editor.png" width="230" alt="Progressive task editor bottom sheet" />
      <br />
      <sub><b>Progressive Task Editor</b></sub>
    </td>
  </tr>
</table>
</div>

---

## Highlights

| Pillar | What it means in practice |
| :--- | :--- |
| **100% Offline & Private** | All tasks, checklists, and categories stay in local Room storage on your device. No accounts, no cloud lock-in. |
| **Focused Daily Planning** | Today progress header, scrollable ±30-day date strip, month calendar grid, and smart date grouping keep today's work front and center. |
| **Native Material Design 3** | Warm Paper light and Deep Charcoal dark palettes, Dynamic Color on Android 12+, and true edge-to-edge layouts for Android 15 & 16. |

---

## Features

### Today Dashboard & Calendar
- **Daily progress overview** — See today's completed/total count and overdue badge at the top of your list, automatically refreshing at midnight and across date or timezone changes.
- **Scrollable ±30-day date strip** — Browse 30 days back through 30 days forward with month labels and automatic re-centering. Tap any day to focus on that date, or tap again / tap **All days** to return to the full list.
- **Month calendar browser** — View per-day task counts across the full month grid (including adjacent-month days) and jump directly to any date.

### Task Capture & Checklists
- **Progressive task editor** — Fast bottom-sheet capture with the task title up front and expandable options for notes, priority chips (`Low`, `Medium`, `High`), checklist subtasks, 1-tap due date chips (`Today`, `Tomorrow`, `Pick date & time`), inline repetition rules, and categories.
- **Smart date carry-over & draft safety** — Adding a task while browsing a day automatically pre-fills that date (including past dates); unsaved drafts survive screen rotation and prompt before discarding edits.
- **Checklist subtasks** — Break tasks into steps with live progress badges on task cards, automatic checklist resets for recurring tasks, and full undo support on delete and reset.

### Organization & Quick Actions
- **Grouped Pending & Completed tabs** — Automatically groups pending tasks into `Overdue`, `Today`, `Tomorrow`, `Upcoming`, and `Anytime` when sorted by date, alongside a `Completed` tab with live count badges.
- **Views & custom categories** — Switch between `All Tasks`, `Starred`, `Repeating`, `Archive`, and color-coded custom categories managed directly from the navigation drawer.
- **Sort, search & swipe gestures** — Sort by due date, priority, or title; search titles and descriptions from the toolbar; swipe right to complete or reopen, swipe left to delete, all backed by Undo.
- **Home screen widget** — Scrollable widget displaying pending tasks right on your home screen.

### Reminders, Backups & Localization
- **Exact alarms & deep linking** — Schedules reminders via `AlarmManager.setAlarmClock()` with **Complete** and **10-minute Snooze** notification actions; tapping a reminder opens straight to that task's editor.
- **Flexible repetition** — Repeat tasks daily, weekly, or monthly with custom intervals and optional end dates.
- **AES-256 encrypted backups** — Export password-protected JSON backups covering tasks, categories, and checklists, and restore in **Add** (duplicate-safe merge) or **Replace** mode.
- **13 languages** — English, Arabic, Chinese, Dutch, French, German, Italian, Japanese, Korean, Portuguese, Russian, Spanish, and Turkish.

---

## Download

- **Google Play:** [To-Do: Task List & Reminder on Play Store](https://play.google.com/store/apps/details?id=io.github.jwtiyar.simplertask)
- **Direct APK:** Download the latest signed release from [GitHub Releases](https://github.com/jwtiyar/To-Do-List/releases/latest)

### Requirements
- Android 8.0 (API 26) or higher
- Notification permission for reminders on Android 13+

---

## Tech Stack

| Layer | Technology |
| :--- | :--- |
| **Language** | Kotlin 2.0 (JVM 17) |
| **Architecture** | MVVM + Repository pattern + Hilt DI |
| **UI & Theming** | Material Design 3, ViewBinding, Dynamic Color, Edge-to-Edge (Target SDK 36) |
| **Persistence** | Room + KSP (versioned schema migrations) |
| **Concurrency & Lists** | Kotlin Coroutines, Flow, Jetpack Paging 3 |
| **Backup Security** | AES-256 encrypted JSON export/import |

---

## Build

Requires **JDK 17** and Android SDK (Compile SDK 36).

```bash
# Run unit tests
./gradlew testDebugUnitTest

# Build debug APK
./gradlew assembleDebug

# Build signed release APK
./gradlew assembleRelease

# Build signed Android App Bundle (Google Play)
./gradlew bundleRelease
```

---

## Contributing

Contributions are welcome!

1. Fork the repository
2. Create a feature branch (`git checkout -b feat/my-feature`)
3. Commit your changes (`git commit -m "feat: add my feature"`)
4. Push to your branch (`git push origin feat/my-feature`)
5. Open a Pull Request

---

## Author & License

Built by **Jwtyar Nariman** — [@jwtiyar](https://github.com/jwtiyar) · <jwtiyar@gmail.com>

Licensed under the **GNU General Public License v3.0**. See [LICENSE](LICENSE) for full terms.
