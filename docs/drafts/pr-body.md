# DRAFT — pull-request body

Draft for review only. Nothing is submitted; the user submits everything from
their own terminal. The PR target was marked "TBD by the user" in the
integration doc, so this body assumes the most likely case (merge of
`feature/upstream-2.5.0` into the fork's `main`) and can be trimmed for other
targets — sections are independent.

---

**Suggested title:** Merge upstream v2.5.0 into the achievement fork (2.5.0-achievements.1)

## What this does

Rebases the achievement-enabled SilksongAndroid fork onto upstream v2.5.0
(`jakobkhansen/SilksongAndroid`, `b15d4a3`, tag `v2.5.0`) on branch
`feature/upstream-2.5.0`. Upstream's delta since the fork's v1.0.3 baseline is
131 commits: GOG game-file and cloud-save support, game files in app storage,
the "Change game files" flow, building with the Unity engine the game files
were made with, and fixes to dual-screen crest behavior, controller/input
handling, and the builder/native build paths.

## How the merge was done

- Absorbed the upstream delta via a real three-way merge (merge commit
  `22da194`). All 15 file conflicts were resolved by content with the upstream
  architecture winning as the base — no blanket `ours`/`theirs`. Files touched
  on only one side were taken as-is from that side.
- Fork adaptations re-applied as grafts on top: Steam sign-in (QR and password)
  with ownership verification, Steam Cloud saves and Save History, achievement
  sync/viewer/reconciliation, dual-screen map/inventory/crest views, pre-launch
  resolution and FPS options, launch readiness, local save backups, and the
  in-app Credits & licenses screens.
- Upstream v2.5.0's one-time 720p first-run default was intentionally dropped;
  the fork keeps its user-configured resolution behavior on top of upstream's
  window-based handling (`ResolutionConfigurator`).

## Verification status (honest)

- CI run `52892817727` built an APK at tip `90afe38` (artifact
  `HollowKnight-Silksong-Steamsync.28-90afe38`, 27.7 MB). The manifest fix in
  `tools/depot-to-apk/build.sh` was verified end-to-end by that run.
- `4b975bd` (on-device patch-compile fix: `CanResetAchievements` override,
  provisional member name) post-dates that CI run and awaits a rebuild.
- No device testing has passed yet. The APK has never run on device; the first
  AYN Thor Max port attempt failed at on-device patch compilation before any
  runtime test. All fork features (Steam auth/QR, ownership checks, achievement
  sync/viewer/reconciliation, dual-screen views, controller/touch,
  resolution/FPS options, launch readiness, save backups) are untested in
  practice.

## Notes for reviewers

- This repo is a porting toolkit for legitimately obtained game files; no game
  data is included. Licenses (MIT and third-party) are respected; see the
  Credits & licenses screens and NOTICE.md.
- No secrets or credentials are present in the diff.
- Changelog entry: `## 2.5.0-achievements.1` (CHANGELOG.md).