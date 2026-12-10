# Contributing

This is a small project run like a small team: one maintainer (Peter), AI agents doing much of the implementation, and every change reviewed before it reaches `main`. Outside contributions are welcome through the same process.

## The flow

```
issue ──▶ branch ──▶ draft PR ──▶ CI green ──▶ AI review ──▶ findings fixed/answered ──▶ ready ──▶ squash merge
```

1. **Issue first.** Every PR closes one issue. The issue says what and why, has an `area:` and `type:` label, and sits in a stage milestone.
2. **Branch** from `main`: `<type>/<issue>-<short-slug>`, for example `feat/4-room-sqlcipher` or `ci/2-android-workflow`.
   Types: `feat`, `fix`, `refactor`, `chore`, `ci`, `docs`, `test`.
3. **Small PRs.** One concern per PR. Aim for under ~400 changed lines excluding generated files; split otherwise.
4. **Open as draft** with the PR template filled in, including `Closes #<issue>` and the privacy-impact box.
5. **CI must pass.** Required check: `android` (lint, unit tests, debug build). From Stage 2 also `worker`.
6. **AI review** (see below). Every finding is either fixed in a new commit or answered in a reply with the reason it is not a problem.
7. **Mark ready.** The maintainer can review at any time and ask for changes.
8. **Squash merge.** The PR title becomes the commit on `main`, so it must be a Conventional Commit:
   `feat(android): store usage in encrypted Room database`. The branch is deleted on merge.

## AI review

Two layers, so a missing token or a flaky action never blocks work:

| Layer | When | Gate? |
|---|---|---|
| **Agent self-review.** The agent that wrote the change runs the `code-review` skill (Claude Code) over the PR diff and posts the findings as a PR comment titled `AI review`. | Before marking the PR ready | Yes: no PR is marked ready with an unanswered finding |
| **Claude review in GitHub Actions** (`.github/workflows/claude-review.yml`). Runs when a PR is opened ready or marked ready (not on every push), posts inline comments. | Automatically | Advisory: not a required check |

For changes to security-sensitive code (key handling, auth, anything that sends data off the phone), the self-review runs at a higher effort level and the PR gets the `type:security` label.

## Merge rules

- `main` is protected by a ruleset: PR required, required checks green, linear history, no force push, no deletion.
- Squash merge only.
- **Who merges.** The maintainer delegated merging to the agent on 2026-12-10: the agent squash-merges its own PR once the required checks are green and every AI review finding is fixed or answered.
- **What waits for the maintainer.** A PR that changes what leaves the phone, or carries the `type:security` label, is merged only after the maintainer's explicit OK.
- **Never the bypass.** Agents never use the ruleset bypass; it exists only for the maintainer in an emergency.
- A PR that changes what leaves the phone (new permission, network call, new data field) needs an explicit line in the PR description and the maintainer's approval in a review comment.

## Commits

- Inside a branch, commit as often as useful; history is squashed on merge.
- Agent commits end with `Co-Authored-By: Claude <noreply@anthropic.com>`.
- Never commit secrets. `local.properties`, `.dev.vars`, `.env*`, keystores and `google-services.json` are git-ignored, and GitHub push protection is on.

## Labels and milestones

- Area: `area:android`, `area:worker`, `area:docs`, `area:ci`
- Type: `type:feature`, `type:bug`, `type:chore`, `type:security`
- Mode: `mode:local`, `mode:relay`, `mode:cloud`
- Flow: `needs-peter` (a hand step or decision), `blocked`, `good first issue`

One milestone per stage. A milestone's description holds its "done when" line, and it closes only when that line is true on a real phone.

## Building and testing

```bash
cd android
./gradlew lint testDebugUnitTest assembleDebug
```

On a Mac, point `JAVA_HOME` at Android Studio's bundled JDK. CI runs the same Gradle tasks.
