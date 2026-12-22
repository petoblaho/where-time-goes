# Security policy

## Reporting a vulnerability

Please report vulnerabilities privately through GitHub: **Security → Report a vulnerability** on this repository. Do not open a public issue.

You can expect a first reply within a week. This is a personal project maintained in spare time, so there is no bounty.

## Scope

- The Android app in `android/`.
- From Stage 2, the Cloudflare Workers in `worker/` and the MCP connector.

## Design principles

- The app collects only per-app daily totals: package name, app label, foreground time and launch count.
- In local-only mode the APK has no `INTERNET` permission.
- The optional summary file (off by default) is the only usage data that leaves the app: yesterday and the last 7 days as plain text (screen time, most used apps, pickups, longest session, first, last and late-night use), in a file the person picked. Whoever runs that storage can read it.
- Secrets are never in the repository or the APK; GitHub secret scanning and push protection are on.
- Backups are disabled so usage data is not copied into cloud backups.
