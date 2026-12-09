# Architecture

WhereTimeGoes lets you ask an AI assistant ("how much Instagram this week?") about your own phone usage, while you decide how much of that data ever leaves the phone.

Nothing in this document beyond Stage 1 is built yet. It is the design the later stages implement.

## Hard rules

1. **The AI never touches a database.** Every AI request goes through our own MCP server and its fixed, read-only tools. No database connector, no SQL tool, not even during development.
2. **The phone is the source of truth.** It always keeps its own history. The cloud is only an optional mirror.
3. **Read-only.** No AI tool can change or delete data.
4. **Each user sees only their own data.** The user id always comes from a verified token, never from tool input (see "Isolation without row-level security").

## Privacy modes

The user picks a mode in the app's settings.

| | 1. Local only | 2. Relay | 3. Cloud |
|---|---|---|---|
| Where usage history lives | Phone | Phone | Phone, plus a copy in D1 |
| AI access | None | MCP → relay → phone | MCP → D1 |
| What the server stores | Nothing | Account, device, push token. No usage data | Account, device, daily per-app totals |
| Works while the phone is offline | n/a | No: the AI gets `phone_unreachable` | Yes |
| Answer speed | n/a | A few seconds (push round trip) | Fast |
| Battery | Lowest | Small cost per AI question | One upload about every 6 h |

In every mode Claude and ChatGPT see only the answers a tool returns, and those stay in that chat's history, as with any connector.

The server enforces the mode, not only the app: each device row holds its `mode`; `/ingest` rejects uploads from devices not in mode 3, and in mode 2 the mcp Worker never queries usage tables. In mode 1 the device is not registered at all.

## Components

```
                         ┌──────────────── Cloudflare ────────────────┐
Claude / ChatGPT ─OAuth─▶│ usage-sync-auth  ◀─Service Binding─┐       │
        │                │  (OAuth server, Google login, /pair)│       │
        └──MCP (Bearer)─▶│ usage-sync-mcp ──────────────────────┘      │
                         │  (7 tools, /ingest, /relay/answer)          │
                         │    │ D1 usage-sync   │ RelayWait DO   │ KV  │
                         └────┼─────────────────┼────────────────┼─────┘
                              │                 │ FCM push        │
Phone (WhereTimeGoes) ──HTTPS, device token─────┴─────────────────┘
```

| Resource | Name | Holds |
|---|---|---|
| Worker | `usage-sync-auth` | `@cloudflare/workers-oauth-provider` 1.x as the OAuth authorization server: Dynamic Client Registration and Client ID Metadata Documents, `/authorize` with Google as the upstream login, consent page, Google-account allowlist, `/pair` for the phone, token validation for the mcp Worker |
| Worker | `usage-sync-mcp` | OAuth resource server around a stateless Streamable HTTP MCP handler (Agents SDK `createMcpHandler`), the 7 tools, `/ingest` (mode 3), `/relay/answer` (mode 2) |
| Service Binding | `AUTH_SERVER` (mcp → auth) | Token checks without a public round trip |
| KV namespace | `OAUTH_KV` | OAuth grants and tokens, stored hashed or encrypted by the library |
| D1 database | `usage-sync` (EU jurisdiction) | `users` (keyed by Google `sub`), `devices`, `app_usage_daily` (mode 3 only) |
| Durable Object | `RelayWait` | One instance per relay request: holds the open tool call up to 20 s until the phone answers, then forgets it |
| Cron trigger | daily, on mcp | Mode 3 retention cleanup, expired relay ids, expired OAuth data |

Both Workers use `compatibility_flags = ["nodejs_compat", "global_fetch_strictly_public"]` and have their own `wrangler.jsonc`. The only OAuth scope is `usage:read`.

### Data model (D1)

- `users(id, google_sub UNIQUE, email, created_at)`
- `devices(id, user_id, name, mode, token_hash, fcm_token, last_seen_at, revoked_at)`
- `app_usage_daily(user_id, device_id, day, package, app_label, foreground_ms, launches)`, primary key `(user_id, device_id, day, package)`, mode 3 only.

Schema changes only through `worker/migrations/*.sql` and `wrangler d1 migrations apply`.

### Isolation without row-level security

D1 has no row-level security, so rule 4 is enforced like this:

- All SQL lives in one module (`worker/shared/db.ts`). Every function takes a `userId` that comes only from the verified token's props or from the device-token lookup.
- No tool accepts a user id or SQL. Inputs are dates, app names and limits, validated with zod.
- A test suite with two users asserts that every tool for user B returns nothing of user A's.
- If other users ever join, `app_usage_daily` can move to one SQLite-backed Durable Object per user for physical separation.

## Authentication

### Claude and ChatGPT

Both support OAuth with Dynamic Client Registration or a Client ID Metadata Document; ChatGPT has no API-key option, so per-user OAuth is required.

- The auth Worker is the OAuth server. Its login is "Sign in with Google" in the browser; only allowlisted Google `sub` values get past it.
- Claude and ChatGPT receive our own `usage:read` tokens. Google's tokens never reach them and are not stored.
- An unauthenticated call to the MCP endpoint gets `401` with `WWW-Authenticate: Bearer resource_metadata="…"`.
- Redirect URIs: Claude's web callback, Claude Code's loopback callbacks, and ChatGPT's callback shown when the connector is created.

### The phone

- **Sign-in (Stage 1b):** Credential Manager with Sign in with Google, requesting only `openid email profile`, with the Web client ID as `setServerClientId` and a random nonce. In mode 1 the ID token is used once and thrown away.
- **Pairing (modes 2 and 3):** the app POSTs a fresh Google ID token to `/pair`. The auth Worker verifies issuer, audience (the Web client ID), expiry, nonce and `email_verified`, checks the allowlist, finds or creates the user by `sub`, and returns a per-device token. The server keeps only its SHA-256 hash; the phone keeps it wrapped by a Keystore key. Devices can be revoked one by one.

The same Google identity is used in the app and in the AI's browser login, so the AI sees exactly that user's devices and data.

## Mode 2: relay

```
Claude / ChatGPT ─▶ mcp Worker ─FCM data push─▶ phone (answers from its local DB)
        ▲              │   ▲                         │
        └─ tool result ┘   └──── /relay/answer ◀─────┘  (HTTPS, device token)
```

1. The AI calls a tool. The mcp Worker checks the token, finds the user's relay-mode device, creates a single-use request id and a `RelayWait` Durable Object for it.
2. It sends a high-priority FCM data message (silent) with the request id, tool name and parameters. Never usage data.
3. The phone runs the same query on its local database and POSTs the result to `/relay/answer` with its device token.
4. The Durable Object hands the result to the waiting tool call. Nothing is written to a table.
5. After 20 s without an answer, the tool returns a normal result with `status: "phone_unreachable"` (see [tools.md](tools.md)), so the AI explains it instead of failing.

Request ids are single-use and expire after 30 s, so a replayed answer is ignored. There is no "answer later" queue, because holding answers would break this mode's promise.

The MCP server instructions tell the AI that relay answers can be slow or missing, to say so plainly when `phone_unreachable` comes back, to suggest opening the app, and never to guess numbers.

FCM details: the app initialises Firebase from `local.properties` values (no `google-services.json`, no Google Services Gradle plugin), so self-hosters plug in their own project. The Worker signs a short JWT with WebCrypto for a service account that has only the FCM sender role.

Android may deprioritise silent high-priority pushes, and Samsung puts rarely used apps to sleep, so the app's relay settings explain "Never sleeping apps" and offer a **Test now** round trip.

## Mode 3: cloud

- The phone uploads daily per-app totals for the last 7 days about every 6 hours to `/ingest`; the server upserts them, never shrinking a stored day.
- Tools answer from D1 through the data-access module.
- Retention setting (30 / 90 / 365 days or forever) enforced by the daily cron, and "delete my cloud data now".
- Leaving mode 3 deletes the user's cloud rows after a confirmation.

## On the phone

| Threat | Protection |
|---|---|
| Someone opens the app on an unlocked phone | App lock with `BiometricPrompt` (biometric or device PIN) on open and after 60 s in the background; `FLAG_SECURE` hides screens from Recents and screenshots |
| Data copied off via backup or adb | `allowBackup="false"` and data-extraction rules that exclude everything |
| Raw database file read on a rooted or stolen phone | SQLCipher database with a random 256-bit passphrase wrapped by an AES-256-GCM Android Keystore key (StrongBox when available) |
| A second account on the same phone | One database per Google account, named by a hash of the `sub` |

The Keystore key does not require a fresh biometric, because the background collector must write while the phone is locked. The biometric gate protects the screens, not the key. Binding the key to biometrics would mean collecting only while the app is open, and Android keeps only about a week of detailed usage, so days would be lost.

Android modules: `:app` (activity, Compose navigation, theme, WorkManager scheduling), `:core:data` (Room, collector, key management), `:core:tools` (the 7 tool queries over the local database, returning the same JSON as the server), `:core:auth` (sign-in, app lock).

## Stages

| Stage | Done when |
|---|---|
| 1 Local only | The app shows numbers matching Digital Wellbeing within a few minutes a day, with no network use |
| 1b Sign-in and app lock | The app can't be opened without biometric or PIN, the database copied off the phone is unreadable, and after the one-time sign-in the app makes no network calls |
| 2 Cloud mode and MCP | Claude and ChatGPT answer the same questions; a call without a token gets 401; data is reachable only through the mcp Worker |
| 3 Relay mode | Answers arrive within a few seconds on a locked phone; no usage rows exist in D1 |
| 4 Other users | Only if someone asks: invite-only sign-ups, privacy policy, account deletion, rate limits, self-hosting guide |
| 5 Public | Optional: custom domain, connector directory and app listings |

## Self-hosting

Everything is designed to run on your own accounts: your own Cloudflare account (the free plan covers one user), your own Google Cloud project and OAuth clients, and your own Firebase project. Then "who can see my data" becomes "only you".
