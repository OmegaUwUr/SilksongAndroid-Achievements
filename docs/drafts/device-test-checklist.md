# DRAFT — AYN Thor Max device-test checklist

Draft for review only; untracked. Companion to the port-run report the user is
expected to send from the rebuilt APK (built from `4b975bd`). Ground rules:
never fabricate results; never artificially award achievements; record what was
actually observed, and mark anything not exercised as "not tested".

## 0. Port-time gate (must pass before anything else)

- [ ] Launch the launcher APK on the Thor Max; reach the SetupActivity flow.
- [ ] On-device patch compilation completes for all steps: `compilePatches`,
      then `compile` / `compileIo` / `compileShims` (identify which step, if any,
      fails).
- [ ] If it fails: capture the verbatim error block including `(line,col)`
      positions and paste the full log — do not paraphrase. The failing step
      name matters (it distinguishes patch-source errors from upstream-API
      mismatches in the other compile steps).
- [ ] After a successful compile, note whether the `CanResetAchievements`
      override on `AndroidSteamOnlineSubsystem` compiled clean (confirms or
      corrects the provisional member name from `4b975bd`).

## 1. First launch / baseline

- [ ] Game launches to menu without crashing; record engine/game-file versions shown.
- [ ] Save backup created/verified for a fresh profile.

## 2. Steam integration

- [ ] Sign-in via QR code (and password path as fallback).
- [ ] Ownership check passes/fails correctly for an owned account.
- [ ] Negative case: non-owned account is rejected gracefully (no crash loop).

## 3. Achievements

- [ ] Sync pulls the real profile state; viewer lists them correctly.
- [ ] Reconciliation runs without corrupting the local cache.
- [ ] No achievements awarded artificially; any unlock observed must come from
      actual gameplay. Record which ones, honestly.

## 4. Fork UI features

- [ ] Dual-screen views: map/inventory/crests on the second display.
- [ ] Controller input and touch controls both work in-game.
- [ ] Pre-launch resolution and FPS options apply (and survive relaunch).
- [ ] Launch readiness gating behaves as designed.

## 5. Saves & cloud

- [ ] Steam Cloud save upload/download round-trip.
- [ ] Save History entries appear for changes.
- [ ] Local save backups restore correctly after a rollback test.

## 6. Wrap-up record (to fill in after the run)

- Device: AYN Thor Max; Android version: ____; launcher commit: `4b975bd` (+ any later).
- CI rebuild that produced this APK: ____.
- PASS/FAIL per section above, with logs/attachments for anything FAIL.
- Outstanding errors (if the port gate failed): verbatim blocks only.