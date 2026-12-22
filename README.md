# WhereTimeGoes

A personal Android app that records how much time you spend in each app, keeps that record on your phone, and (in later stages) lets an AI assistant such as Claude or ChatGPT answer questions about it through a dedicated MCP connector.

It reads per-app foreground time from Android's `UsageStatsManager`: the same signal Digital Wellbeing uses.

## Status

**Stage 1, local only.** The app stores usage in a database on the phone and shows it in its own screens. The APK has no `INTERNET` permission and sends nothing anywhere by itself. Optionally, and off by default, it keeps one small summary file (yesterday and the last 7 days) up to date in a place you pick, such as your own Google Drive, so an assistant like Claude can read it there.

| Stage | What it adds | State |
|---|---|---|
| 1 Local only | On-phone database and screens, accuracy check against Digital Wellbeing | in progress |
| 1b Sign-in and app lock | Google sign-in, biometric/PIN lock, encrypted database per account | planned |
| 2 Cloud mode and MCP | Optional upload to a Cloudflare Worker + D1, MCP connector for Claude and ChatGPT | planned |
| 3 Relay mode | AI questions answered by the phone itself; nothing stored on a server | planned |

## Privacy modes (planned)

Design details: [docs/architecture.md](docs/architecture.md); the AI tools: [docs/tools.md](docs/tools.md).

1. **Local only:** data never leaves the phone.
2. **Relay:** the AI's question is pushed to the phone, the phone answers it; the server stores no usage data.
3. **Cloud:** daily per-app totals are uploaded to your own Cloudflare account so the AI can query them while the phone is offline.

## What is collected

Per day and per app: package name, app label, foreground time, picture-in-picture time and launch count, and the two times split by hour of the day (the hours stay on the phone). Per day also: pickups, quick checks, longest session, first and last use and late-night time; these leave the phone only through the optional summary file. No content, notifications, location or contacts.

## Build

Requirements: Android Studio (its bundled JDK), Android SDK, a phone with USB or wireless debugging.

```bash
cd android
cp local.properties.example local.properties   # then set sdk.dir
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Open the app, tap **Grant usage access** and turn it on. On Samsung, also add the app to *Settings → Battery → Background usage limits → Never sleeping apps*, otherwise One UI stops its background work.

## Battery

No alarm or wakelock, and no service for collecting. WorkManager copies the usage log into the local database about every 6 hours, with flex so Android can batch it, and skips the run while the battery is low. The optional pause (a card before an app you chose opens, off by default) is the one thing that runs a foreground service: only while it is switched on for at least one app, it checks about four times a second, while the screen is on, which app is in front, so the card is there before the app is seen.

## How time is measured

Foreground time is built from `ACTIVITY_RESUMED` / `ACTIVITY_PAUSED` events and split at local midnight. Android keeps that detailed history for only about 7 to 10 days, so the app's database is the long-term record and a stored day is never shrunk by a later, shorter read.

## Contributing and security

See [CONTRIBUTING.md](CONTRIBUTING.md) for the development process and [SECURITY.md](SECURITY.md) for reporting vulnerabilities.

## License

[Apache-2.0](LICENSE)
