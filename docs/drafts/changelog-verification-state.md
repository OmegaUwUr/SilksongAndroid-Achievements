# DRAFT — CHANGELOG.md "Verification state" correction

Draft for review only; nothing committed. Target: `CHANGELOG.md`, the single
"Verification state:" line inside the `## 2.5.0-achievements.1` entry
(currently line 15).

## Current text (stale)

> Verification state: the merge is complete at the tree level. No APK has been
> built from it yet, and no device testing on the AYN Thor Max has been done
> for this revision.

Why it is stale: CI *has* built an APK from this revision (run `52892817727`
at tip `90afe38`, artifact `HollowKnight-Silksong-Steamsync.28-90afe38`). The
device-testing half of the sentence is still accurate and must stay so.

## Proposed replacement

> Verification state: CI has built a launcher APK from this revision (GitHub
> Actions run `52892817727` at tip `90afe38`, artifact
> `HollowKnight-Silksong-Steamsync.28-90afe38`). The on-device patch-compile
> fix (`4b975bd`) post-dates that run and awaits a CI rebuild including it. No
> device testing has passed yet: the first AYN Thor Max port attempt failed at
> on-device patch compilation before any runtime test, and this revision's APK
> has never run anywhere. Steam sign-in/QR/ownership checks, achievement
> sync/viewer/reconciliation, dual-screen views, controller/touch,
> resolution/FPS options, launch readiness, and save backups remain untested
> on device; no achievements have been awarded or verified in testing.

## Optional additional bullet (only if you want the fix commit reflected)

The `2.5.0-achievements.1` entry currently has no bullet describing `4b975bd`.
Optional addition after the README bullet:

> - Fixes on-device patch compilation against v2.5.0 game assemblies: overrides
>   the new `CanResetAchievements` capability flag on
>   `AndroidSteamOnlineSubsystem` to report `false`, consistent with the
>   existing unlock-only reset behavior. The member name is provisional until
>   confirmed against the real compile log.