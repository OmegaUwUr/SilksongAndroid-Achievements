# DRAFT — final report section for docs/INTEGRATION-2.5.0.md

Draft for review only; not committed, not appended to the integration doc.
Intended as new section 7, after "## 6. Risks and open questions".

---

## 7. Final report — outcome, attribution fix, and verification baseline

### Outcome

The merge completed as `22da194` (parents: `6ee316d`, the analysis-docs commit,
and upstream `b15d4a3`, tag `v2.5.0`). All 15 conflicts were resolved by
content with the upstream architecture winning; the fork's adaptations were
re-applied as grafts on top: Steam sign-in (QR and password) with ownership
verification, Steam Cloud saves and Save History, achievement sync/viewer/
reconciliation, dual-screen map/inventory/crest views, pre-launch resolution
and FPS options, launch readiness, local save backups, and the Credits &
licenses screens.

Commit counts on `feature/upstream-2.5.0` (verified 2026-12-31):

| Delta | Count |
|---|---|
| Upstream baseline `d5042758` → `b15d4a3` (v2.5.0) | 131 commits |
| Fork-only vs v2.5.0 (`b15d4a3..feature/upstream-2.5.0`, incl. fix commit `4b975bd`) | 253 commits |
| Total branch history | 447 commits |

### Attribution fix

Five integration commits were rewritten under `Aatu Pulkkinen
<aatupulkkinen@icloud.com>` (the repository's configured git identity). The
rewrite changed only author/committer name and email: trees, commit messages,
dates, and parents are byte-for-byte preserved, and the upstream base commits
are untouched. The old pre-rewrite tip was `3bbc265`; a temporary backup branch
was deleted after confirmation, so pre-rewrite SHAs survive only in reflogs.

Post-fix chain (newest first):

```
4b975bd  fix for compiling issue            (2026-12-31 08:02:44 +0200)
90afe38  build: manifest resizeableActivity (tip when CI run verified; full SHA
         90afe3829c8c1df5a8f92cb47ea7d802facccb86, 2026-12-31 04:51:30 +0200)
95f2fc5  launcher fix
0f99b23  changelog/docs
22da194  merge (parents 6ee316d + b15d4a3, tag v2.5.0)
6ee316d  analysis docs
```

### Verification baseline

- CI run `52892817727` (workflow_dispatch, "Build APK" #5, 7m49s) built an APK
  at tip `90afe38`; artifact `HollowKnight-Silksong-Steamsync.28-90afe38`,
  27.7 MB, rev 28 matching APP_REVISION. This pins the pre-fix build; it does
  not include `4b975bd`.
- The manifest fix in `tools/depot-to-apk/build.sh` (~lines 358–377) was
  verified end-to-end by that run; no further build verification is needed for
  it.

### Patch-compile fix (provisional pending device log)

The first AYN Thor Max port attempt failed at on-device patch compilation.
`4b975bd` adds an override of the new abstract member `CanResetAchievements`
on `AndroidSteamOnlineSubsystem` (returning `false`, consistent with the
existing unlock-only `ResetAchievements()` behavior). The recorded error
mis-transcribed the class name ("AndroidOnlineSubsystem"); investigation ruled
out stale sources (`compilePatches` re-extracts patch sources from APK assets
every run) and confirmed the class exists only in current repo code. The exact
member name could not be verified locally against v2.5.0 game assemblies, so
this fix is provisional until the user's port/compile log confirms it. A second
compilation error remains unaccounted for; the full verbatim error blocks (with
line/column positions and the failing compile step) are required to close this
out.

### Device testing status

Zero successful device tests to date. The APK has never run anywhere: Steam
auth/QR, ownership checks, achievement sync/viewer/reconciliation, dual-screen
views, controller/touch, resolution/FPS options, launch readiness, and save
backups are all untested in practice. No achievements have been awarded or
verified.