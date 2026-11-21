# To-Do: Task List & Reminder

An offline, privacy-first task and reminder app for Android.

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](https://www.gnu.org/licenses/gpl-3.0)
[![Latest Release](https://img.shields.io/github/v/release/jwtiyar/To-Do-List?label=Release&color=blue)](https://github.com/jwtiyar/To-Do-List/releases/latest)
[![API](https://img.shields.io/badge/API-26%2B-brightgreen.svg)](https://android-arsenal.com/api?level=26)
[![Target SDK](https://img.shields.io/badge/Target%20SDK-36-blueviolet.svg)](https://developer.android.com/about/versions/16)

## Features

### Design & layout
- **Material 3 interface.** Warm Paper light palette and Deep Charcoal dark palette with Cobalt-Indigo accents, dynamic color on Android 12+, and Light / Dark / System theme selection.
- **Android 15 and 16 edge-to-edge.** Draws cleanly behind system bars with cutout-aware padding across main screens, dialogs, and Settings.

### Task capture & organization
- **Speed-first task editor.** Create or edit tasks from a single bottom sheet with priority chips (Low, Medium, High), 1-tap due date quick chips (`Today`, `Tomorrow`, `Pick date & time`), inline repetition rules, and category assignment.
- **Grouped Pending list.** Automatically groups pending tasks into `Overdue`, `Today`, `Tomorrow`, `Upcoming`, and `Anytime` when sorted by date, alongside a `Completed` tab with live count badges.
- **Views & Categories.** Switch between `All Tasks`, `Starred`, `Repeating`, `Archive`, and color-coded custom `Categories` (add or delete categories directly from the navigation drawer).
- **Sorting & search.** Sort by due date, priority, or title, and search across task titles and descriptions from the toolbar.
- **Swipe gestures & Undo.** Swipe right to complete a pending task or reopen a completed task, swipe left to delete, or tap checkboxes with Undo support.
- **Home screen widget.** Scrollable widget showing pending tasks directly on your home screen.

### Reminders & repetition
- **Exact alarms & deep linking.** Schedules reminders through `AlarmManager.setAlarmClock()`, supports Complete and 10-minute Snooze notification actions, and opens straight to the task editor when you tap a reminder.
- **Repeating tasks.** Repeat tasks daily, weekly, or monthly with custom intervals and optional end dates.

### Backup & privacy
- **AES-256 encrypted backups.** Password-protect exported JSON backup files and restore anytime in Add or Replace mode.
- **100% offline.** All tasks and categories stay in local Room storage on your device with no account or cloud sync.

## Requirements

- Android 8.0 (API 26) or higher
- Notification permission for reminders on Android 13+

## Download

- **Google Play:**
  [<img src="https://play.google.com/intl/en_us/badges/static/images/badges/en_badge_web_generic.png" alt="Get it on Google Play" height="60">](https://play.google.com/store/apps/details?id=io.github.jwtiyar.simplertask)

- **Direct APK:** Download from [GitHub Releases](https://github.com/jwtiyar/To-Do-List/releases/latest)

## Build

Compile with Gradle:

```bash
# Debug APK
./gradlew assembleDebug

# Release APK
./gradlew assembleRelease

# Release App Bundle for Google Play
./gradlew bundleRelease
```

## Tech stack

- **Language:** Kotlin 2.0
- **Architecture:** MVVM with repository pattern and Hilt DI
- **UI:** Material Design 3, ViewBinding, dynamic color
- **Database:** Room with KSP
- **Concurrency:** Coroutines, Kotlin Flow
- **Paging:** Jetpack Paging 3

## Contributing

1. Fork the repository
2. Create your feature branch (`git checkout -b feature/my-feature`)
3. Commit your changes (`git commit -m 'Add my feature'`)
4. Push the branch (`git push origin feature/my-feature`)
5. Open a Pull Request

## Author

**Jwtyar Nariman**

- Email: <jwtiyar@gmail.com>
- GitHub: [@jwtiyar](https://github.com/jwtiyar)

## License

This project is licensed under the GNU General Public License v3.0. See [LICENSE](LICENSE) for details.
