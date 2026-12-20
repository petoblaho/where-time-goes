# usage-sync: notes for Claude Code

`README.md` covers what the app does; `CONTRIBUTING.md` is the development process and is binding for agents too. `docs/architecture.md` is the design for all stages; `docs/tools.md` is the MCP tool contract shared by the Kotlin and TypeScript sides (change it only together with both implementations).

## Process (short form of CONTRIBUTING.md)

- Every change after the initial commit goes through a pull request: one issue, one branch, one PR.
- Branch: `<type>/<issue>-<slug>`, e.g. `feat/4-room-sqlcipher`. Types: `feat`, `fix`, `refactor`, `chore`, `ci`, `docs`, `test`.
- PR title in Conventional Commits form (`feat(android): ...`); it becomes the squash commit message.
- Before asking for review, run the `code-review` skill on the PR diff, post its findings as a PR comment, then fix each one or answer it with a reason.
- Merge your own PR (squash) once CI is green and every AI review finding is fixed or answered (Peter delegated this on 2026-12-10). PRs that change what leaves the phone or are labelled `type:security` wait for Peter's explicit OK. Never use the ruleset bypass.
- Commit trailer: `Co-Authored-By: Claude <noreply@anthropic.com>`. No model names in commits or PRs.

## Code

- `android/`: Kotlin app, package `sk.usagesync` (shown on the phone as WhereTimeGoes; never change the application id, an update would lose the stored history). SDK levels and all versions live in `gradle/libs.versions.toml` (`minSdk 29`, `targetSdk 35`, `compileSdk 37.1`, which Compose 1.13 needs). Dependencies: WorkManager, Room 3 (KSP, schemas committed in `core/data/schemas/`), SQLCipher, Compose with Material 3 Expressive (BOM; the Compose compiler plugin version must equal the Kotlin version AGP runs, `kotlin` in the catalog).
- Modules: `:app` (Compose UI in `sk.usagesync.ui`: onboarding until Usage access is granted, then a Today / Trends / Insights / Settings shell; `CollectWorker` scheduling; UI tests run under Robolectric), `:core:data` (`UsageStore` over the Room `UsageDatabase`, `KeyManager`, `UsageCollector`, package `sk.usagesync.core.data`; declares `PACKAGE_USAGE_STATS`), `:core:tools` (`UsageTools`: the docs/tools.md queries over `UsageReader`, typed results in unrounded ms; screens use it too; `top_apps`, `daily_totals` and `usage_by_app` so far), `:core:auth` (sign-in and app lock, stub). The app manifest removes `INTERNET` with `tools:node="remove"` so no library can add it before Stage 2.
- Stage 1 (current): local only. `CollectWorker` copies usage events into the encrypted local DB (`local.db`, SQLCipher; its random key is wrapped by an Android Keystore key and stored in `noBackupFilesDir`) every ~6 h. Unit tests run Room under Robolectric with the framework SQLite driver; SQLCipher itself only runs on a device. The APK has no `INTERNET` permission; keep it that way until Stage 2.
- History settings (`HistorySettings`, Settings screen): keep forever (default), 365, 90 or 30 days, and hours on or off. `CollectWorker` prunes before each collection; the default never deletes.
- App categories (`AppCategory`, `Category`, `AppCategories` in `:core:data`): built-in ones plus the user's own (plain preferences `custom_categories`, id `custom:<uuid>`; made in App detail or Settings > Categories, renamed and deleted there; deleting sends its apps back to automatic). Per app: the user's choice (plain preferences `categories`), then a built-in list of well-known apps, then `ApplicationInfo.category`, else Other. Resolved live, never stored in the DB. `TopApps.byCategory` in `:core:tools` groups a ranking; Today has an Apps / Categories switch and App detail a category menu. Not an MCP tool yet.
- Habits (`DayHabits`, table `day_habits`): per day pickups (unlocks), quick checks (unlocked sessions under 2 min), longest session, first use (from 5:00) and last use, late-night time (before 5:00, from 23:00). Counted by `HabitsCounter` in the same pass over the events as the times, written only together with the day. Not an MCP tool yet.
- Quieter phone (`QuietStep`, `QuietPhonePreferences` in `:core:data`, `QuietPhoneCard` on Insights): one-time changes picked from the week's habits (grey screen from an hour before the usual last use, notifications off and home screen for the most-opened app). The app only opens the system pages and remembers what the person marked as done (plain preferences `habits`); it changes no setting and stores no usage numbers there. Tone: describe, never judge, no targets or streaks.
- A stored day never shrinks: Android drops detailed events after ~7 to 10 days, so the DB is the long-term record.
- Toolchain: AGP 9.5.3 (built-in Kotlin), Gradle 9.9.3 wrapper. On the Mac build with Android Studio's JDK: `JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew assembleDebug`.
- Battery: no foreground services, alarms or wakelocks.
- Secrets: never committed. `local.properties`, `.dev.vars`, `.env*`, keystores and `google-services.json` are git-ignored; each has an `.example` file where needed.
