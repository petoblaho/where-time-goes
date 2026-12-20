# Tool contract

The 7 read-only MCP tools. The same contract is implemented twice: in TypeScript on the mcp Worker over D1 (mode 3), and in Kotlin in `:core:tools` over the phone's database (used by the app's screens, and by relay mode 2). Both sides are tested against the JSON examples in this file, so **a change here is a change to both implementations**.

## Common rules

- Every tool is annotated `readOnlyHint: true` (ChatGPT treats unannotated tools as write actions and asks the user to confirm each call).
- Dates are `YYYY-MM-DD` in the phone's local time zone. `start` and `end` are inclusive. A range longer than 400 days is rejected.
- `app` inputs accept a label or a package name and match case-insensitively (substring of the label, or exact package). In `usage_by_app`, several matches are all listed. In `app_trend` and `compare_periods`, which need one app, several matches return `invalid_input` with the candidates so the AI can ask.
- Launchers and system UI are left out of rankings and totals unless `exclude_system` is `false` (default `true`).
- An app's minutes include time it was only visible, such as a video in picture-in-picture. Totals (`total_minutes` of `top_apps`, and `daily_totals`) count that time only while no other counted app was in front, such as over the home screen, so the same minutes never count twice, as in Digital Wellbeing. The apps can add up to more than the total.
- Every number is computed from the stored milliseconds and rounded only on output, half up: minutes to whole minutes, shares and ratios to 3 decimals. Totals, averages and shares are never computed from already-rounded values.
- Results describe the user's one active device (see architecture.md, "One active device per user").
- No tool takes a user id, device id from another user, or SQL.

### Envelope

Every successful result is wrapped in the same envelope:

```json
{
  "status": "ok",
  "mode": "cloud",
  "timezone": "Europe/Bratislava",
  "data_through": "2026-12-09T10:00:00+01:00",
  "result": { }
}
```

`mode` is `cloud` or `relay`. `data_through` is the time of the newest collected event: in cloud mode the last upload, in relay mode the phone's last collection.

### Errors

Invalid input is a normal result, not a protocol error, so the AI can correct itself:

```json
{ "status": "invalid_input", "message": "end (2026-12-01) is before start (2026-12-07)" }
```

In relay mode, when the phone does not answer within 20 seconds:

```json
{
  "status": "phone_unreachable",
  "mode": "relay",
  "waited_seconds": 20,
  "last_seen": "2026-12-08T11:42:00+01:00",
  "likely_reason": "Phone offline, or the wake-up was delayed by battery saving.",
  "suggestion": "Open the WhereTimeGoes app on the phone, or try again in a minute."
}
```

## Tools

| Tool | Input | Returns |
|---|---|---|
| `usage_by_app` | `start`, `end`, optional `app` | minutes and launches per app per day |
| `top_apps` | `start`, `end`, optional `limit` (1 to 50, default 10) | apps ranked by total minutes, with share of total |
| `daily_totals` | `start`, `end` | total minutes and launches per day |
| `compare_periods` | `a_start`, `a_end`, `b_start`, `b_end`, optional `app`, optional `limit` (default 10) | per-app minutes in each period and the change |
| `app_trend` | `app`, optional `weeks` (1 to 52, default 8) | minutes per ISO week |
| `list_apps` | optional `search` | packages and labels seen in the data |
| `sync_status` | none | the user's devices, their mode, last contact, newest day |

All tools except `sync_status` and `list_apps` also accept `exclude_system` (boolean, default `true`).

### usage_by_app

Input:

```json
{ "start": "2026-12-07", "end": "2026-12-08", "app": "instagram" }
```

`result`:

```json
{
  "apps": [
    {
      "package": "com.instagram.android",
      "label": "Instagram",
      "days": [
        { "day": "2026-12-07", "minutes": 42, "launches": 17 },
        { "day": "2026-12-08", "minutes": 35, "launches": 12 }
      ],
      "total_minutes": 77,
      "total_launches": 29
    }
  ]
}
```

Days with no use are omitted. Without `app`, every app with use in the range is listed, ordered by `total_minutes` descending.

### top_apps

Input:

```json
{ "start": "2026-12-01", "end": "2026-12-07", "limit": 3 }
```

`result`:

```json
{
  "total_minutes": 1260,
  "apps": [
    { "rank": 1, "package": "com.google.android.youtube", "label": "YouTube", "minutes": 310, "launches": 41, "share": 0.246 },
    { "rank": 2, "package": "com.instagram.android", "label": "Instagram", "minutes": 245, "launches": 96, "share": 0.194 },
    { "rank": 3, "package": "com.android.chrome", "label": "Chrome", "minutes": 180, "launches": 58, "share": 0.143 }
  ]
}
```

`total_minutes` covers all apps in the range, not only the listed ones, and `share` is the app's part of all apps' minutes added up, so shares sum to 1.

### daily_totals

Input:

```json
{ "start": "2026-11-21", "end": "2026-11-23" }
```

`result`:

```json
{
  "days": [
    { "day": "2026-11-21", "minutes": null, "launches": null },
    { "day": "2026-11-22", "minutes": 0, "launches": 0 },
    { "day": "2026-11-23", "minutes": 188, "launches": 121 }
  ],
  "average_minutes": 94
}
```

Every day in the range is listed, including days with no use, so gaps are visible. A day with no data at all (before collection started, or not yet uploaded) has `"minutes": null, "launches": null` and is left out of the average. A day whose total isn't whole is marked `"partial": true` and is also left out of the average: today, which is still growing, and a day whose start Android had already dropped when it was first collected.

### compare_periods

Input:

```json
{ "a_start": "2026-11-24", "a_end": "2026-11-30", "b_start": "2026-12-01", "b_end": "2026-12-07", "limit": 2 }
```

`result`:

```json
{
  "a": { "start": "2026-11-24", "end": "2026-11-30", "total_minutes": 1400 },
  "b": { "start": "2026-12-01", "end": "2026-12-07", "total_minutes": 1260 },
  "apps": [
    { "package": "com.instagram.android", "label": "Instagram", "a_minutes": 320, "b_minutes": 245, "change_minutes": -75, "change_ratio": -0.234 },
    { "package": "com.google.android.youtube", "label": "YouTube", "a_minutes": 280, "b_minutes": 310, "change_minutes": 30, "change_ratio": 0.107 }
  ]
}
```

Apps are ordered by the absolute `change_minutes`, largest first. `change_ratio` is `null` when `a_minutes` is 0.

### app_trend

Input:

```json
{ "app": "YouTube", "weeks": 3 }
```

`result`:

```json
{
  "package": "com.google.android.youtube",
  "label": "YouTube",
  "weeks": [
    { "iso_week": "2026-W48", "start": "2026-11-23", "minutes": 295 },
    { "iso_week": "2026-W49", "start": "2026-11-30", "minutes": 310 },
    { "iso_week": "2026-W50", "start": "2026-12-07", "minutes": 64, "partial": true }
  ]
}
```

The current week is included and marked `partial`. If `app` matches several apps, the tool returns `status: "invalid_input"` with the candidates in `message`, so the AI can ask which one.

### list_apps

Input:

```json
{ "search": "insta" }
```

`result`:

```json
{
  "apps": [
    { "package": "com.instagram.android", "label": "Instagram", "is_system": false, "first_day": "2026-11-23", "last_day": "2026-12-09" }
  ]
}
```

Without `search`, all apps seen in the data are listed, ordered by label.

### sync_status

Input: `{}`

`result`:

```json
{
  "devices": [
    {
      "name": "Galaxy S24",
      "mode": "cloud",
      "last_seen": "2026-12-09T10:02:00+01:00",
      "newest_day": "2026-12-09",
      "oldest_day": "2026-11-22"
    }
  ],
  "note": "Cloud mode: data is uploaded about every 6 hours, so today's numbers can lag."
}
```

In relay mode `sync_status` is itself a live round trip to the phone: `oldest_day` and `newest_day` come from that answer and are not stored. If the phone does not answer, the result is `phone_unreachable` with `last_seen` from the device row. `note` says answers come live from the phone and may be slow or unavailable.
