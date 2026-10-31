# Testing

## T-09 to T-11 on-device scoring and Fix it — 2026-10-31

Built from `code/` with Gradle JDK 21 (JetBrains Runtime 21.0.11) and run on the Medium Phone API 36 x86_64 emulator (virtual-scene back camera; its zoom range is 1.0x only, so the zoom suggestion and zoom fix were exercised only in unit tests). Assisted by Anthropic Claude.

- `assembleDebug`, `testDebugUnitTest`, `lintDebug`: **Pass**. 56 unit tests pass, including 14 in `ShotScoringTest` (candidate grid, lighting rules, score mapping, zoom/EV targets, unsupported controls, photo mode, bands, invalid model output). Lint has no warnings in the new files.
- `detekt` and `ktlintCheck` fail as they did on the branch base (pre-existing issues in older files). The only remaining new item is detekt `TooManyFunctions` on `MainActivity` (36/30; it was already 31/30).
- AC-04 / AC-05 (Manual): Score this view showed "Scoring on this phone…" while the preview stayed live, then a 0-10 score, band, three dimension scores and one Start here line. The logcat entry `FrameSense: Scored 37 views` confirms real inference. After the app-start preload, a requested score took about 1 s; without preload, the first score took 6-15 s.
- AC-06 / AC-07: the card offered **Fix it · +0.5 EV**. Tapping it changed the camera to +0.5 EV, showed the applied values, and switched the button to **Undo fix · back to 1.0x, +0.0 EV**; Undo restored +0.0 EV.
- AC-08 / QR-02 (Live): scores refreshed about every 3 s (1.1-2.3 s per inference on the emulator). No inference ran during a 10 s pause or 8 s with the app in the background; Resume restarted sampling.
- AC-10 / AC-11 subset: after capture, Score this photo showed PHOTO SCORE with "Next time" advice and no Fix button; the photo was not changed.
- History: Manual and photo results were written to Room as `ON_DEVICE_FRAMESENSE` with scores and advice; Live refreshes were not written.
- Model-swap refactor (`ShotScorer` / `CropRankerSpec`), same day: 60 unit tests pass, including `CropRankerSpecTest` and two calibration tests. On the emulator, Score this view logged `Scored 37 views with framesense-mnv3s-baseline-1`, so the model loaded through the spec and passed the input/output shape check; the result was written to Room. The mismatch error path, for a model whose shape does not match its spec, was not exercised.
- Not yet verified: physical phones (iQOO Z1, OnePlus 13R, Samsung S24 Ultra), the zoom fix on a device with optical/digital zoom, the dashed Better frame on a real scene, AC-12 with a forced model failure, and TalkBack (QR-03). Score calibration has not been reviewed against human judgement.

## T-08 local history and AI Compose — 2026-10-30

- The user reports running the updated app without an obvious problem. Specific database persistence, camera controls, and cloud request results were not supplied and are not claimed as verified.
- An earlier Room-only Android Studio `:app:assembleDebug` build succeeded before the subsequent cloud and UI changes.
- A later CLI build and unit-test attempt stopped before compilation because Gradle could not establish a loopback connection.
- Still to verify: a manual or photo demo score persists across restart; AI Compose confirms before sending, cancellation sends nothing, and a configured service returns and applies a valid plan. Capture remains app-private until the user saves to Photos; enhancement is unavailable.
- A separate gallery or backup application may synchronize photos saved to the device gallery according to its settings.

## T-05 migration status

No fresh build, automated tests or device checks were performed for this migration. Historical prototype verification is recorded in [code/README.md](../code/README.md#validation-and-limits); it does not establish that the migrated branch passes. The template examples below are not actual test results.

## T-06 UI checks — 2026-10-27

Checked on the Medium Phone API 36 emulator with JDK 21. The debug build and installation succeeded in Android Studio.

- Mock AC-05 presentation: randomized scores render in the translucent card; Details expands and collapses. No real analysis was verified.
- AC-03 presentation subset: only one live-camera action button is visible per page; left/right swipes work and generating a score preserves its action page. The filled preview has no letterbox bars, camera controls use a translucent gradient, and status fits on one line with full details available by tapping it. Near-top tap focus reported `focused`.
- AC-09 regression subset: capture saved an image using the viewfinder aspect ratio, and Take another returned to the live preview. This does not verify the complete AC-09 save/retake specification.
- Camera-mode demonstration: Manual/Live controls appear before capture. Manual generates one sample score when requested. Live updates randomized sample scores about every three seconds; Pause retained all four displayed values across a wait longer than two update intervals, and Resume generated a fresh result. These are UI demonstrations, not real inference or completed AC-08 coverage.
- Source navigation: capturing from Live opens Original with Live camera available separately from the guidance modes. A requested photo score stayed unchanged across a Live update interval. Returning through Live camera restored the selected Live mode; switching to Manual cleared the camera score and enabled Score this view. Photo operations remain separate swipe pages, and the enhancement page displays its AI upload notice. Enhanced-image comparison was not exercised.

## T-07 package organization — 2026-10-29

- Android Studio `:app:assembleDebug`: **Pass** on Medium Phone API 36 / configured JDK. The build reported one Kotlin warning at `ui/camera/ViewfinderOverlay.kt:52`.
- Install/run action: installation completed successfully on the Medium Phone API 36 target. The camera and photo interaction flows were not manually rechecked after the package move.
- No unit or instrumentation tests were run for T-07.

**Owns:** how each acceptance criterion is verified, and the latest results.
**Does not own:** the criteria themselves (see [spec.md](../spec.md)) or test commands (see [README](../README.md#checks)).

**Due:** M3 (started) · M4 (complete)

[Back to INDEX](../INDEX.md)

---

## Acceptance Criteria Verification

Refer to criteria by ID; do not restate them here. Every must-have criterion needs at least one entry.

| AC | Method | Test Name or Manual Steps | Last Result | Date |
|----|--------|---------------------------|-------------|------|
| *AC-01 (example)* | *Unit* | *`AddTaskViewModelTest.savesTrimmedTitleOnce`* | *Pass* | *[date]* |
| *AC-03 (example)* | *Manual* | *Save two tasks, force-stop the app, enable airplane mode, relaunch; confirm both tasks appear.* | *Pass* | *[date]* |
| AC-[xx] | [Unit / UI / Manual] | [test name or steps] | [Pass / Fail] | [date] |

*Method:* Unit · UI (automated) · Manual. Name the test framework in each test entry or in [design.md](../design.md#5-tech-stack).

## Quality Requirements Verification

| QR | How It Was Checked | Last Result | Date |
|----|--------------------|-------------|------|
| QR-[xx] | [steps or tool] | [Pass / Fail] | [date] |

## Devices and Configurations Tested

- [e.g., Pixel 8 emulator, API 35, light and dark theme]
- [e.g., Physical device model, API level]

## Known Issues

[Link to open GitLab issues labeled `bug`, or list them briefly with their AC IDs.]
