# Upstream v1.0.3 → v2.5.0 integration — analysis and plan

Phase 2 of the update of this repository (the achievement-enabled fork) to the
latest stable upstream release of `jakobkhansen/SilksongAndroid` (v2.5.0,
2026-12-13). This document is the written analysis required before integration
begins; the integration report will be appended to it as work lands.

## 1. Baseline determination

The fork was created from file uploads (2026-09-09) and shares **no Git
history** with upstream, so the fork point had to be established by content.

Method: for every upstream commit between 2026-08-01 and 2026-09-20, the
number of files that differ between that commit and `main` of this repository
(over the common file set) was counted. The minimum is:

- **Baseline: upstream tag `v1.0.3` = commit `d5042758` (2026-08-29).**
  37 common files differ; the next-best candidates (2026-08-27/30) differ by
  38+ files. The tag `v1.0.3` points at exactly this commit.
- All 37 differing files were inspected: every one is a change made on this
  side only (no file contains upstream content newer than v1.0.3).

Consequences:

- Upstream delta to absorb: `d5042758..b15d4a3` (v2.5.0), **131 commits**,
  170 files (97 added, 70 modified, 2 deleted, 1 renamed), +30 949 / −2 821.
- This side's delta against the baseline: **57 files added, 36 files
  modified, 0 deleted**. Nothing in the baseline was dropped.

## 2. Scale of the two deltas

### 2.1 Upstream (v1.0.3 → v2.5.0), 131 commits

| Range | Commits | Content |
|---|---:|---|
| v1.0.3 → v1.1.0 | 31 | Launcher/depot hardening, settings, build-process work |
| v1.1.0 → v2.0.0 | 52 | **Dualscreen v3 rewrite** (`tools/silksong-patches/src/dualscreen/Ds*.cs`), `directpresent.c`, resolution rework, `AspectGate` |
| v2.0.0 → v2.1.0 | 13 | Mod-system foundations (`tools/mod-weaver/`, `tools/bepinex-shim/`) |
| v2.1.0 → v2.2.0 | 5 | Mod weaving build-time integration (`mods.stamp`, `mods.converted`) |
| v2.2.0 → v2.3.0 | 14 | **GOG support**, cloud saves, `DepotCopy`, `CloudStore`, `AssetDigest`, `BuildInstallation` |
| v2.3.0 → v2.4.0 | 2 | **Sea of Sorrow quickfix**: dynamic Unity engine selection (`UnityFetcher.ENGINE` pin), re-port flow |
| v2.4.0 → v2.5.0 | 14 | Native build fix (`34f47af`, no `xargs -P` on Android 8–10), builder .NET console output (`7382eb7`), pad event arrival order (`e815fd7`), patch test harness (`tools/silksong-patches/tests/`), dualscreen polish (`DsToolTween`, `DsTrashArt`, `DsZoomSlider`) |

Notable deletions: `AnimatorRebindFix.cs` and `WormAnimatorFix.cs` were
removed upstream in `8ac3274` ("patches: drop the animator rebind
workarounds") along with their `entrypoints.json` entries.

### 2.2 This repository (v1.0.3 → fork `main`), 57 + 36 files

Added (all preserved verbatim by the merge):

- **Steam / achievements (in-game):** `tools/silksong-patches/src/{AndroidSteamOnlineSubsystem,SteamAchievementRepair,SteamAchievementToast}.cs`, `app/src/main/cpp/steam/{steam_api_shim.c,CMakeLists.txt}`, `patches/achievements.patch.00–02`, `overlay/…/cpp/CMakeLists.txt`.
- **Launcher (Steam integration):** `SteamAccountActivity.kt`, `AchievementViewerActivity.kt`, `AchievementService.kt`, `AchievementFeed.kt`, `AchievementDisplayStore.kt`, `AchievementPreviewView.kt`, `SteamOwnership.kt`, `SteamProfile.kt`, `SteamStatusTextView.kt`, `SteamAbiAudit.kt`, `CloudStatusTextView.kt`, `CloudMenuButton.kt`, `SaveHistory*.kt`, `LocalSaveBackup.kt`, `LaunchOptions.kt`, `LaunchReadiness.kt`, `OfficialSteamAssetView.kt`, `CreditsDialog.kt`, `AboutButton.kt`, dashboard widget views (`AppButtons`, `ResponsiveDashboard`, …), `res/drawable/{ic_dashboard_*,launcher_*}.xml`.
- **Release tooling:** `.github/workflows/build-apk.yml`, `APP_REVISION`, `BUILD_APK.md`, `CHANGELOG.md`, `CREDITS.md`, `docs/VERSIONING.md`, `tools/depot-to-apk/fetch-steam-icon.py`, safe launcher foreground icon.

Modified shared files (the merge must keep these semantics):

- Package/branding: `com.hollowknacksilksong.steamsync`, label "Silksong SteamSync", APK name `HollowKnight-Silksong-Steamsync.<APP_REVISION>.apk` (`Makefile`, `tools/depot-to-apk/{build.sh,dev.sh}`).
- Dependency substitution for the maintained JavaSteam fork with
  `storeUserStats` (`app/../build.gradle.kts`, `settings.gradle.kts` Sonatype snapshots repo) — required for achievement writes back to Steam.
- In-app attribution staging of `CREDITS.md`/`NOTICE.md`/`LICENSE`
  (`app/build.gradle.kts` `stageCredits`).
- Shell: `FLAG_KEEP_SCREEN_ON` in `PlayerActivity.java`; generated-manifest
  entries for `SteamAccountActivity`/`AchievementViewerActivity` plus an
  `aapt2` manifest assertion in `build.sh`; executable bit on `build.sh`.
- `entrypoints.json`: + `SteamAchievementRepair.Bootstrap`,
  `AndroidSteamSubsystemInstaller.Bootstrap`.
- Launcher UI: dashboard redesign (`LauncherActivity.kt`, `activity_launcher.xml`,
  `activity_settings.xml`, `strings.xml`, `colors.xml`), `SettingsActivity.kt`,
  `SilksongApp.kt` (SteamCrypto install order), `SteamCloudClient.kt` (fork
  API), `NativeBuild.kt`, `SetupActivity.kt`, `LoginActivity.kt`,
  `CloudSync.kt`, `SettingsStore.kt`.
- Patches: `ResolutionConfigurator.cs` (dual-screen resolution handling),
  `Settings.cs` (package path comment), `dualscreen/{DsConfig,DsProbe}.cs`.
- Docs: `README.md`, `NOTICE.md`, `COPILOT.md`, `DUALSCREEN-V2.md`,
  `silksong-patches/README.md`, `release.yml`, docker entrypoint/Dockerfile.

## 3. Integration strategy

A true Git merge is used, with the fork point pinned explicitly as the merge
base (there is no discoverable common ancestor):

```
git merge-tree --write-tree --merge-base d5042758 feature/upstream-2.5.0 b15d4a3
```

- The result is committed as a **merge commit with two parents**: this branch
  (full fork history, 247 commits) and upstream `b15d4a3` (full upstream
  history, all 131 delta commits stay reachable and attributed).
- No blanket `ours`/`theirs`. Every conflict is resolved by content.
- Files touched on only one side are taken as-is from that side (the three-way
  rule), which is exactly "structured history integration": the upstream delta
  is absorbed commit-attributably, and this side's delta survives untouched.

Dry-run result: **15 conflicts**, everything else auto-merges, including all
57 added files and the small adaptations listed in §2.2
(`Makefile`, `dev.sh`, `PlayerActivity.java`, `entrypoints.json`, `Settings.cs`,
`DsProbe.cs`, docker files, `COPILOT.md`, …).

## 4. Per-file conflict plan

Both sides rewrote parts of these files against the v1.0.3 baseline:

| File | Upstream change | Fork change | Resolution |
|---|---|---|---|
| `tools/depot-to-apk/build.sh` | +52 lines: engine pinning, mod weave steps, build-process fixes | PKG/label/APK name, Steam activities in generated manifest, `aapt2` assertion, +x | Take upstream body, re-apply fork adaptations (PKG, label, APK name, manifest entries, assertion, mode 755) |
| `app/.../ResolutionConfigurator.cs` | +771: full rework — resolution is the player's; short-side key; works with v2.5.0 engine | ~71 lines of dual-screen-aware tweaks | Rebase fork's dual-screen behavior onto the new file; verify against `AspectGate` (new entrypoint) so no double-application |
| `LauncherActivity.kt` | +427: re-port flow, mod/GOG/depot UI, settings | Dashboard redesign (card grid, buttons) | Structural merge: upstream's flow logic + fork's dashboard UI; both are largely additive |
| `CloudSync.kt` | −217: rewritten around `CloudStore`/`AssetDigest` | +5 small fork changes | Take upstream rewrite, re-apply fork's additions where they still make sense |
| `activity_launcher.xml` | +48 | −303 (redesign) | Fork layout wins (it is the fork's UI); upstream's new widgets only if referenced by merged activity code |
| `activity_settings.xml` | +124 (mod/GOG settings) | −236 (redesign) | Merge: fork's redesigned structure + upstream's new setting rows |
| `strings.xml` | +46 | +278 (new UI strings) | Union; upstream wins on duplicate keys, fork wins on fork-only keys |
| `SilksongApp.kt` | +71: process log header, crash handler | +32: SteamCrypto install order | Union; keep fork's SteamCrypto-first ordering and upstream's crash handler |
| `SteamCloudClient.kt` | −18: fork-independent API adjustments | −93: JavaSteam fork API | Fork wins (it targets the substituted fork), keep upstream's unrelated lines |
| `SettingsStore.kt` | +105: new settings (mods, GOG, re-port) | +45: fork settings | Union of both key sets |
| `CloudSync.kt`/`CloudMenuButton` interplay | — | fork-only file | Kept; wire into merged launcher |
| `AndroidManifest.xml` | +11 | −92 (rebuild for fork activities) | Fork's manifest with upstream's additions (permissions etc.) folded in |
| `app/build.gradle.kts` | +34 | +7 (`stageCredits`) | Union |
| `cpp/CMakeLists.txt` | +7 (directpresent.c etc.) | +5 (steam shim) | Union — both native objects must build |
| `NOTICE.md` / `README.md` | Attribution + docs updates | Fork's own README/NOTICE | Merge both attributions; README describes fork + upstream features; NOTICE unions both |

## 5. Post-merge cleanup (separate commits)

1. Remove `AnimatorRebindFix.cs` / `WormAnimatorFix.cs` if still present —
   upstream dropped them intentionally (`8ac3274`) and the merged
   `entrypoints.json` no longer references them. (The merge keeps them only
   because this side never touched them; dropping them is upstream's intent.)
2. Verify `entrypoints.json` references match compiled classes exactly.
3. Cross-check `strings.xml` keys vs layout/code references (Kotlin + XML).
4. `NOTICE.md`/`CREDITS.md`/`README.md` final pass: both attributions, no
   stale upstream-only claims, fork identity intact.
5. Bump `CHANGELOG.md`; `APP_REVISION` bump per fork convention at delivery.

## 6. Risks and open questions

- **`ResolutionConfigurator` rework is the biggest semantic overlap** with the
  fork's dual-screen work. Upstream v2.0.0 added `AspectGate` as a separate
  entrypoint; the fork's configurator changes predate it. Must confirm the
  merged behavior does not double-apply resolution/aspect logic and that
  dual-screen (map/inventory/crests on the second display) still drives the
  same code paths.
- **JavaSteam fork substitution** (`io.github.joshuatam:javasteam:1.8.0.1-26-SNAPSHOT`)
  is a SNAPSHOT dependency on Sonatype snapshots. Upstream v2.5.0's
  `SteamCloudClient.kt` changes were made against the stock 1.8.0 API; the
  fork's client targets the fork API. The merged client must compile against
  the substituted fork — flagged for the build step.
- **Launcher UI merge** is the most subjective part; upstream added
  re-port/mod/GOG flows that the fork's dashboard must expose (settings
  entries, re-port button) or the fork's UX silently loses features.
- **Build/test**: full verification needs the Android toolchain + a Steam/Steam
  depot (15 GB, not in repo). At minimum: Gradle launcher unit tests,
  `dotnet` patch build of `tools/silksong-patches` (or `check.ps1` if the
  depot is available), `dotnet` mod-weaver tests (upstream added them), and
  the APK pipeline via GitHub Actions `build-apk.yml`.
- Push/publish blocked on GitHub SSH key confirmation; fork/PR target TBD by
  the user. Nothing is pushed without explicit approval.

## 7. Device verification: automatic Steam-session recovery

On 2027-01-02, the user reported building and installing the APK after pushing
`1a1bba5`, porting the game, and seeing the missing achievements sync to Steam.

Evidence: `silksong-log-20270102-120948.txt`, AYN Thor, Android 13:

- 12:04:17: STORE rejected a missing SteamID and triggered a fresh-session rebuild.
- 12:04:19: recovery authenticated using the saved refresh token, without manual re-login.
- 12:04:20: ownership and depot checks completed; recovery mapped 56 achievement names.
- 12:04:23: the next STORE retry submitted six achievements in two stat blocks; Steam returned `OK`, `outOfDate=false`, and `failedValidation=0`, followed by STORE success (log lines 367-389).
- Steam reflected Online presence with AppID 1030300 at 12:04:21 and cleared playing state after GameActivity stopped at 12:06:33 (log lines 383-394).

This capture verifies successful automatic recovery and achievement writes. Transient-failure retry spacing and terminal expired-token/ownership-denial paths still require separate device exercises. The user reports that the functionality they tested works; this log does not independently establish full dual-screen or controller coverage.
