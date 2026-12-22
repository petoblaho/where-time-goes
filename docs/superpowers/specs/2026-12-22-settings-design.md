# Settings: short page, Categories and Pause on their own screens

Approved by Peter on 2026-12-22. Issues #119, #120, #121.

## Why

Settings is one long page. Categories lists only the person's own ones and sends them to App detail to move apps one by one. Pause mixes rules per app with a wait for all apps, offers only the five most opened apps, and "When it matters" hides three rules (late night, a heavy hour, every fifth open past the usual), so nobody can tell what a combination does.

## Goals

- Settings is a short list of rows that say their current state; each opens a screen.
- Every category shows its apps; several apps can be added at once.
- Every measured app can get a pause, and everything about a pause belongs to that app.
- Every combination of pause settings can be said in one sentence, and the screen says it.
- App detail leads to the app's own settings: category (as before) and pause.

Not goals: a new permission, network use, a change to the database, or categories an app shares.

## Settings page (#119)

- Your apps: Pause before opening ("On for 1 app"), Categories.
- Your data: Data and history (where the data is, what is kept, what is stored now), Summary for an assistant (On / Off).
- This app: Language, Usage access, Battery, Source code, Version.

Sub-screens have a back button and no bottom navigation, like App detail. System back closes one level. Settings keeps its scroll position.

## Categories (#120)

- List: every category in the app's usual order, Other last, each with its first apps and "+N"; then Add category.
- One category: its apps, each with Move (any category, or Automatic); Add apps; Rename and Delete for own ones only.
- Add apps: search, checkboxes, each app's current category; saved in one write.
- A new category goes straight to Add apps.
- An app is in exactly one category, so no time counts twice.
- Listed: every app in the stored history. System apps are left out unless the person put one in a category. Order: most opened over the last 7 days, then most used.

## Pause (#121)

- List: search; "On" first; then every measured, still installed app in the same order. An app with a pause is always listed, so it can be switched off.
- One app: a switch; when the card comes; the wait; one sentence that says the result.
- When: every open, or after a daily limit of 15, 30 or 60 minutes.
- Wait: None, 3, 5, 10 s, or Grows. Grows starts at 3 s and goes through 5 and 8 to 10 s.
  - Every open: past the app's usual number of opens, as before.
  - Daily limit: one step for every further third of the limit, so 10 s at twice the limit or earlier.
- Newly switched on: every open, Grows.
- "When it matters" and its three reasons are removed. The late-night rule goes with it; Peter accepted that.

### Saved rules

Stored as `MODE:minutes:wait:grow|fixed`. A rule from an older version, `MODE:minutes`, is read with the old wait for all apps, which stays stored but is no longer written:

| Old | Becomes |
|---|---|
| `EVERY_TIME`, `AFTER_LIMIT` | the same, with the old wait and whether it grew |
| `WHEN_IT_MATTERS` | every open, Grows (from the old wait if it was 3 or 5 s, else 3 s) |

A growing wait from 0 or 10 s never changed anything, so it is read as a fixed one. The day a pause began is kept.

## Approaches

- Pause A (chosen): two questions per app, when and how long. B: keep the three modes and only move the wait per app; "When it matters" stays unclear. C: one preset per app; no control over seconds.
- Categories: own screens (chosen); expanding lists inside Settings make the long page longer; managing from Today is hard to find.

## Calls made while writing this up

The order of the lists, the default for a new pause, the step rule past a daily limit, reading old rules instead of rewriting them, and the grouping of the Settings page.
