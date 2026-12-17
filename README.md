# Portwatch

Portwatch is an Android client for [Portainer](https://www.portainer.io/) that manages Docker containers and Compose stacks from your phone — start, stop, restart, redeploy, and tail live logs. It adds live CPU and memory utilization on every container card, per-container threshold alerts that arrive as background notifications when something spikes or turns unhealthy, and a UI rebuilt in Material 3 Expressive.

## About this fork

This repository is a fork of [althafvly/AndroTainer](https://github.com/althafvly/AndroTainer), another fork of the original [dokeraj/AndroTainer](https://github.com/dokeraj/AndroTainer). All credit for the core app — login (username/password or API key), multi-server/multi-user support, container start/stop/restart/delete, details, and log viewing — goes to those upstream projects. Portwatch was previously named AndroTainer.

### What this fork adds

Adds stack management, visibility and alerting for CPU and memory utilization, modernizes some of the UI, fixes API key login issues, and that's about it.

- **Stack management** — browse the environment's Portainer stacks with per-stack running/total and unhealthy rollups, drill in for env vars, published ports, networks and member containers, start or stop a whole stack, and redeploy it (pull & redeploy for git-backed stacks, re-apply the compose file for file-backed ones). Membership is derived from each container's `com.docker.compose.project` label, so containers started outside Compose are bucketed under “(no stack)” rather than dropped, and the container list gains a stack filter.
- **Live CPU & memory visibility** — each container card shows current CPU % and memory usage (MiB and % of limit), fetched from the Docker stats API. The details page adds health status, restart count, uptime, exit code, and OOM-killed info from container inspect.
- **Sorting & filtering** — sort the container list by name, uptime, creation date, CPU, or memory usage, and narrow it with multi-select state filters (running / healthy / exited / created) alongside live name search. Sort preferences are persisted.
- **Threshold notifications** — set per-container CPU and memory thresholds in the app; a periodic background worker (WorkManager) polls stats and posts a local notification when a threshold is exceeded or a container turns unhealthy, with cooldowns to avoid notification spam.
- **Modernized UI** — migrated the theme to Material 3 (Expressive), refreshed the color system, and updated components (chips, cards, typography) accordingly.
- **Tests & CI** — unit tests for the new stats, sorting, and threshold logic, plus GitHub Actions workflows for debug builds and manually-triggered signed release APKs.

## Screenshots

| Container list | Details & live stats | Threshold alerts | Log viewer |
|:---:|:---:|:---:|:---:|
| <img src="assets/screenshots/container-list.png" width="195" alt="Container list with CPU/memory stats, sorting, filters and search"/> | <img src="assets/screenshots/container-details.png" width="195" alt="Container details with live stats, health, mounts and ports"/> | <img src="assets/screenshots/alerts-dialog.png" width="195" alt="Per-container CPU and memory alert thresholds"/> | <img src="assets/screenshots/log-viewer.png" width="195" alt="Container log viewer with auto-refresh"/> |

*UI previews rendered with mock data.*

## Install

Grab the latest APK from the [Releases page](https://github.com/steven-ahfu/Portwatch/releases), or add this repo to [Obtainium](https://github.com/ImranR98/Obtainium) to get updates automatically:

<a href="obtainium://add/https://github.com/steven-ahfu/Portwatch"><img src="https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png" alt="Get it on Obtainium" height="55"></a>

(Or in Obtainium: Add App → paste `https://github.com/steven-ahfu/Portwatch`.)

## Building

Requires JDK 21 and Android SDK 36.

```bash
./gradlew assembleDebug   # → app/build/outputs/apk/debug/
```

Release builds use the signing environment supplied by CI. Without it, Gradle produces an unsigned APK.

### F-Droid

Run `./gradlew -Pfdroid=true :app:assembleRelease` with an installed JDK 21.
The unsigned APK stays in `app/build/outputs/apk/release/`. This build uses
Inter and JetBrains Mono, skips local signing and leaves `builds/` untouched.

The [fdroiddata draft](docs/f-droid/com.ahfu.portwatch.yml) uses
[reproducible builds](https://f-droid.org/docs/Reproducible_Builds/).
F-Droid rebuilds the app from source and verifies the signed GitHub release
against that build. This keeps the existing signing key and lets users update
across both channels. The private key stays with the release workflow.

Before submitting the draft, replace the release tag in `commit` with its
full Git commit hash and verify the published APK. Keep the versioned
GitHub asset name and add a [changelog](fastlane/metadata/android/en-US/changelogs)
for each version code.

## Credits

- [dokeraj/AndroTainer](https://github.com/dokeraj/AndroTainer) — the original AndroTainer app.
- [althafvly/AndroTainer](https://github.com/althafvly/AndroTainer) — extensive modernization: Kotlin DSL + version catalog, Gradle/AGP/Kotlin upgrades, ViewBinding, KSP, Coil, translations, RTL and accessibility fixes, and lint cleanup.

---------------------------------------------

## License

This fork is distributed under the **GNU General Public License, version 3 only** (`GPL-3.0-only`). See [LICENSE](LICENSE) for the full license text.

Code inherited from [althafvly/AndroTainer](https://github.com/althafvly/AndroTainer) and [dokeraj/AndroTainer](https://github.com/dokeraj/AndroTainer) was received under the Unlicense/public-domain dedication described by those upstream projects. That original grant remains available for the inherited upstream material. Copyrightable changes made in this repository are licensed under GPLv3, and this combined fork is distributed under GPLv3. See [LICENSE-NOTICE.md](LICENSE-NOTICE.md) for details.
