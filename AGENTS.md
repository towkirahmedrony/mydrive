# AGENTS.md

## Project

- Android app "My Drive": Kotlin, Jetpack Compose, Material 3, Navigation-Compose, Room (kapt), WorkManager, Supabase backend.
- App module: `app` · namespace `com.mydrive.app` · minSdk 26 · targetSdk 34 · compileSdk 36.
- Dependencies are pinned in `gradle/libs.versions.toml`. Use those versions.
- Database migrations: `supabase/migrations`.

## Builds: GitHub Actions only

Do **not** build, compile, lint or verify the APK on this local machine. Do not run `./gradlew` here and do not install the Android SDK here.

All builds run on GitHub Actions. Workflow: `.github/workflows/android-build.yml` (name `My Drive Android Build`). Repo: `towkirahmedrony/mydrive`.

The workflow runs on a push to `main` or `master`, and on manual start. It builds the signed release APK, verifies the signature and package, uploads the `My-Drive-APK` artifact and creates release `build-<run number>`.

Use `gh` for every build step:

```bash
# 1. Start a build on a branch (workflow_dispatch)
gh workflow run android-build.yml --ref main

# 2. Watch it
gh run list --workflow android-build.yml --limit 3
gh run watch <run-id> --exit-status

# 3. See why it failed
gh run view <run-id> --log-failed

# 4. Download the APK (artifact or release)
gh run download <run-id> -n My-Drive-APK
gh release download build-<run-number> -p My-Drive-release.apk
```

Rules:

- Push to `main` only when the user asks. A push starts a build by itself.
- A code change is not checked until the Actions run passes. Report the run result, not a local Gradle result.
- If the run fails, read the job log (`gh run view <run-id> --log-failed`), fix the code, then start a new run.

## Skills already installed

The skills below are installed **globally** (not in this repository). Do not search the disk for them.

- Main location: `~/.agents/skills/<name>/SKILL.md`
- Same skills are linked for OpenCode at `~/.config/opencode/skills/<name>/`
- Same skills are linked for Antigravity at `~/.gemini/config/skills/<name>/`

Read one `SKILL.md` only when the task touches its area. Then follow its references.

| Skill | Path | Use it for |
| --- | --- | --- |
| `jetpack-compose-performance` | `~/.agents/skills/jetpack-compose-performance/` | Slow screens, bad recomposition, dropped frames |
| `adaptive` | `~/.agents/skills/adaptive/` | Phone, tablet, foldable and window size layouts |
| `migrate-xml-views-to-jetpack-compose` | `~/.agents/skills/migrate-xml-views-to-jetpack-compose/` | Move View/XML screens to Compose |
| `navigation-3` | `~/.agents/skills/navigation-3/` | Navigation graph, routes, type-safe args |
| `anr-audit-and-fix` | `~/.agents/skills/anr-audit-and-fix/` | App not responding, main thread work |
| `r8-analyzer` | `~/.agents/skills/r8-analyzer/` | Release build shrink, keep rules, missing class errors |
| `testing-setup` | `~/.agents/skills/testing-setup/` | Unit, UI, screenshot test setup |
| `android-intent-security` | `~/.agents/skills/android-intent-security/` | Intent redirection, exported components in the manifest |
| `android-permissions-security` | `~/.agents/skills/android-permissions-security/` | Runtime permissions, custom permissions, services and providers |
| `edge-to-edge` | `~/.agents/skills/edge-to-edge/` | Status bar and navigation bar overlap, insets, IME |
| `android-profiler` | `~/.agents/skills/android-profiler/` | Perfetto traces, CPU/memory profiles, startup, jank |
| `android-cli` | `~/.agents/skills/android-cli/` | Build, install and run the app from the terminal |
| `agp-9-upgrade` | `~/.agents/skills/agp-9-upgrade/` | Android Gradle Plugin 9 upgrade |
| `claude-android-ninja` | `~/.agents/skills/claude-android-ninja/` | Wide Android reference: MVVM, Room, Hilt, Gradle, offline sync. Its `SKILL.md` routes to `references/*-quick.md` first |
| `compose-kotlin-agent-skills` | `~/.agents/skills/compose-kotlin-agent-skills/` | Compose UI, app architecture and Kotlin tests. Sub-skills: `skills/android-kotlin-compose`, `skills/android-kotlin-architecture`, `skills/android-kotlin-testing` |

## Rules

- Check the table above before you install a new skill or download documentation.
- Never run a local Gradle build. Use the GitHub Actions workflow (see above).
- Prefer the project libraries. Do not add a new library for something Room, WorkManager or Compose already does.
- Skills run with full agent permissions. Read a skill before you trust it.
