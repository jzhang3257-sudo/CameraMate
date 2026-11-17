# Testing

## T-20 in-app 360° viewer — 2026-11-16

Assisted by Anthropic Claude. Branch `feature/T-20-panorama-viewer` from `main` at ab9348e.

- `SphereViewTest` (4 tests): the mesh follows the stitcher's equirectangular layout with the start direction centred; the start view centres the start direction with right and up on screen; dragging moves the picture with the finger, pitch stops at 89° and zoom is limited; motion mode starts without a jump, follows the phone's yaw and pitch, and touch mode keeps that heading. Full suite: 89 tests, 88 pass; the one failure is the existing `DirectAiRequestTest`. `lintDebug`: 0 errors, 53 warnings, none in T-20 code.
- **Pixel 10 emulator, with the first real phone panorama (4096 × 2048) copied into the app's panorama folder.** For this check only, the activity was made exported in a local build so `adb am start` could open it; the committed manifest keeps it not exported.
  - The viewer opened facing the window (the capture start), and straight window frames looked straight.
  - Swiping left turned the view right, swiping down looked up at the ceiling, and a double tap returned to the start.
  - **Move phone:** the view did not jump; tilting the emulated phone up looked at the ceiling lights. **Use touch** switched back.
  - Back returned to the camera. No crash.
- **Open 360° photo (2026-11-17).**
  - The phone panorama was added to the emulator's gallery. On the 360° screen, **Open 360° photo** showed the system photo picker. Choosing the panorama copied it to `panoramas/opened/` and opened it in the viewer, facing the window.
  - Choosing a non-360 screenshot left the user on the 360° screen and copied nothing. The toast text was not captured by the UI dump.
  - `onlyTwoToOnePhotosCountAsThreeSixty` covers the 2:1 check. Full suite: 90 tests, 89 pass; the one failure is the existing `DirectAiRequestTest`.
- **Repeated taps on the photo pickers (2026-11-17).** Before the fix, three quick taps on the camera screen's gallery thumbnail stacked two pickers, and Back had to be pressed once per picker. After it, four quick taps opened one picker and one Back returned to the camera. Three taps on **Open 360° photo** also opened one picker, and one Back returned to the 360° screen.
- **Not yet tested:** opening through **View in 360°** after a fresh stitch (needs a complete capture), pinch zoom (the emulator's two-finger input was not used), and motion mode on a real phone.
## T-19 stitch seams — 2026-11-16

Assisted by Anthropic Claude. Branch `fix/T-19-stitch-seams` from `main` at ab9348e.

- **Why.** The first phone test (a living room, saved as `CameraMate_360_20261116-224455.jpg`) showed three problems: a hard brightness step along a frame edge on the floor, a chair and kitchen cabinets cut in half by seams, and a white ceiling region several degrees out of place.
- `SphereStitcherTest`: 8 tests pass. The new `seamsKeepAnObjectWholeInsteadOfCuttingIt` paints an object into one shot across the old midline seam and requires the stitched area to be at least 90 % object or at least 90 % background, not split. The seven T-18 tests still pass.
- **Emulator shot set, stitched off-device at 4096 × 2048 with the same Kotlin code.** Before the change, the window was cut into a pointed arch and the wall panels were split. After it, the window, wall panels and toy cat are whole, and seams run along wall and floor. Seam choice took 1.4 s on a desktop JVM. The set is still misaligned overall, because of the emulator camera's wrong field of view (see T-18).
- **Phone test, 2026-11-17.** Two new living-room sets were stitched on the phone (`CameraMate_360_20261117-172022.jpg`, `CameraMate_360_20261117-172345.jpg`).
  - **Better than T-18:** at eye level, kitchen cabinets, bar stools, stove, fridge, washer, desk and boxes come out whole and continuous, and the chairs are no longer cut in half.
  - **Still poor above about 30° of pitch:** the plain white ceiling shows blocky brightness patches with stepped seams. In the second set, the straight-up shot meets the 45° ring along a hard horizontal line. Near objects (a ceiling bulkhead, the sofa) are distorted, and a person who moved during capture is broken up.
  - **Likely causes:** brightness gains come only from matched overlaps, and a plain ceiling has none; the seam cost counts brightness differences as content differences; poses on the plain ceiling cannot be corrected; and tilting up moves the phone around the body, so close objects show parallax.
  - These are follow-up work. The original shots of these sets were not exported.
- **Not yet tested:** stitch time on a phone, and a re-stitch of a phone set on the desktop (it needs the set's ZIP).

## T-18 guided spherical panorama capture — 2026-11-16

Assisted by Anthropic Claude. Branch `feature/T-18-sphere-panorama-capture` from `main` at 83d3d6f.

- Shot-plan coverage was checked with an independent Python model of the same plan: on a 3° grid, the whole sphere is covered even with every frame shrunk to 85 % of its FOV. Shot counts: 55 for a 40° × 52° lens, 29 for 50° × 64°, 26 for 56° × 72°, 19 for 85° × 105° ultra-wide. `SpherePanoramaTest` repeats this check in Kotlin, along with FOV, pose/projection, capture-gate and manifest tests.
- `installDebug testDebugUnitTest` with JDK 21 (Android Studio's bundled JDK 25 is rejected by this Gradle setup): build and install **pass**; 78 unit tests, 77 pass, including all 11 `SpherePanoramaTest` tests. The one failure is the existing `DirectAiRequestTest.directCompositionUsesHttpsAndValidatesProviderEnvelope` ("Can't reach photo enhancement"); T-18 does not touch that code. `lintDebug`: 0 errors; see the lint entry below.
- CS407_Pixel10 emulator (API 37, virtual-scene back camera), 2026-11-17: the **360°** button appears in Camera controls and opens the capture screen. Start produced an 18-shot plan; the emulator reports an 88° × 104° FOV, zoom 1.0, and no AE/AWB lock, and the lock warning was shown. Auto-capture fired for the horizon, the 45° downward ring and the straight-up shot, each driven by `adb emu sensor set acceleration`. The counter, captured dots, `shot_NN.jpg` files and `capture.json` updated correctly. Yaw could not be driven from the console (injected gyroscope values are overridden), so turning left and right still needs the Virtual sensors panel or a phone. Two layout bugs were found and fixed: the bottom buttons were clipped (a top margin was applied twice under centred gravity), and disabled buttons looked enabled.
- 2026-11-16: merged `fix/T-17-camera-preview-bugs` (16cbda1) into this branch with no conflicts. `installDebug testDebugUnitTest` again: build and install **pass**, 77 of 78 tests pass (same `DirectAiRequestTest` failure). On the Pixel 10 emulator: the main screen opens straight to a live back-camera preview with no "Camera isn't available"; ☷ → 360° → Back returns to a live back-camera preview (camera 10, the virtual scene); with the controls panel open, Back closes only the panel; exiting with Back and reopening twice streams with no camera error.
- Once during this run, before 360° was opened, the main screen switched to the front camera (camera 1) right after the controls panel was opened. It did not happen again in a cold-start repeat, and the earlier step was preceded by an `adb monkey` launch that injects a random event, so the cause is unconfirmed.
- `lintDebug` (2026-11-16): 0 errors. T-18 had 4 warnings: two `PluralsCandidate` warnings, fixed by turning the "N shots" messages into plurals, and two warnings for the 360° screen's portrait lock (`LockedOrientationActivity`, `DiscouragedApi`). The lock is kept on purpose (see design.md) and suppressed with a comment. Total warnings dropped from 57 to 53; the rest are in older code.
- Emulator flow checks after the lint fix (pose set by injecting acceleration, so only targets at the start yaw can be reached): Start takes the horizon shot automatically; tilting 45° down takes the next one (2 / 18). **Undo** returns to 1 / 18 and deletes `shot_11.jpg`. Back and ‹ both open the leave dialog, which reads "1 of 18 shots taken." **Keep shooting** stays on the screen. **Discard** deletes the set folder and returns to a live back-camera preview. **Keep and leave** keeps the folder with `complete: false` and returns to a live back-camera preview. The front-camera switch noted above did not recur in five more openings of the controls panel.
- Finish and Share ZIP on the emulator: the user turned the emulated phone with Extended controls → Virtual sensors → Device Pose for 16 shots. The straight-up and straight-down shots were then completed by injecting acceleration, because the Device Pose sliders stop at about 80° pitch. Finish opened the dialog; Share ZIP opened the system share sheet with `<id>.zip`.

### Stitching on the phone (AC-16), 2026-11-16

- `SphereStitcherTest` (7 tests) renders synthetic spheres through the planned poses. Poses disturbed by up to 2° are recovered to within 0.3°; a field of view recorded 6 % too wide is found as 1.06 ± 0.015; a 25 % brighter shot gets a gain of 0.8 ± 0.05; the stitched image matches the scene (mean error < 6 levels) with no gaps; a featureless scene keeps the sensor poses; the GPano XMP is written and read back. The full suite runs 85 tests and 84 pass; the one failure is the existing `DirectAiRequestTest`. `lintDebug`: 0 errors, 53 warnings, none in T-18 code.
- On the Pixel 10 emulator: Finish → **Make 360° photo** showed progress and then the flat preview. The stitch took 25.4 s for 18 shots at 4096 × 2048. **Save to Photos** created `Pictures/CameraMate/CameraMate_360_<id>.jpg` (4096 × 2048, GPano `ProjectionType=equirectangular` present), and the button changed to "Saved to Photos". **Done** returned to a live back-camera preview. No crash.
- **The emulator cannot judge stitch quality.** Its virtual-scene camera reports a 2.56 × 1.92 mm sensor with a 1.0 mm lens (88° × 104°), but feature matching between its shots (OpenCV, offline) shows the pictures span about 52° × 66°. The plan is therefore made for the wrong lens, and neighbouring horizon shots do not overlap. Sensor and image rotations also disagree by up to 7°, and injected poses do not turn the virtual scene, so the two pole shots show the same view. The stitcher matched only 8 of 82 pairs, kept mostly sensor poses, and the result shows the room's layout with visible misalignment.
- **Not yet tested:** stitch quality, time and memory on a real phone, and opening the saved photo in Google Photos' 360° viewer.
- **Not yet tested on a device:** auto-capture feel and thresholds, AE/AWB lock behaviour, the minimum zoom ratio on the iQOO Z1, OnePlus 13R and S24 Ultra, return to the main camera after Finish, ZIP sharing, and stitching quality of the captured sets.

## T-15 three-style enhancement — 2026-11-02

Implemented with OpenAI Codex assistance. Validation uses Java 17 and the existing Pixel_10 arm64 emulator (Android 17 / API 37); no physical phone is attached. No real photo or paid cloud request was sent during these tests.

- `./gradlew assembleDebug testDebugUnitTest lintDebug`: **PASS**, 67 JVM unit tests. Initial Java 25 attempt failed before compilation; Java 17 resolves it. Lint dependencies were fetched because they were absent from the offline cache.
- `python3 -m unittest discover -s backend`: **PASS**, 19 tests. Covers all style bounds (inclusive endpoints and out-of-range rejection), exact fields/types, duplicates, schema snapshot/prompt agreement and unchanged Compose validation.
- Photo instrumentation: **PASS**, 15 tests in EnhancementFlowTest, ImagePipelineTest, PhotoStorageTest and PhotoImportTest. These use real Android decoding/rendering/MediaStore and deterministic generated gradient fixtures, with simulated HTTP responses. Covers one repair maximum, duplicate request/save suppression, 401 without repair, cancellation/source replacement, four-image expansion/return, scroll state, retained selection and missing-file recovery, per-style saved state, full-size export bytes, original preservation, import format/EXIF and both captured/imported page states across Activity recreation. The final full-page check confirms bitmaps are attached and displayed, exercises Take another without another AI request, and covers result restoration without camera permission. An actual recovery bug found here was fixed: the permission page no longer covers an existing enhancement after Activity recreation. Comparison/expanded screenshots were inspected with generated gradient images; aspect ratio and viewport placement are preserved.
- Full instrumentation suite initially ran 14 tests: 13 passed; existing `CameraControlTest.nonNeutralControlsReachTheLiveCamera` failed waiting 5 seconds for 2× zoom on this emulator. The camera code was not modified. This remains a failed camera-control regression check, not a passing result; verify on a device supporting the requested controls.
- AI Compose and scoring model/geometry contracts pass their JVM regression tests. A real Compose service request, real shutter-to-enhance capture and picker-to-enhance user journeys were not exercised end-to-end. The two page states are tested with generated source files; existing import and rendering tests separately pass.
- Memory is bounded by four <=720-edge comparison bitmaps (at most ~7.9 MiB for square ARGB images), shared by the expanded view. Quality analysis uses <=256-edge arrays. The prior single-photo bitmap cache is cleared when comparison starts; full-size rendering (<=2048 edge) happens only on save. No device heap/low-memory profiling was performed.

### Remaining acceptance work / limits

- Portrait, landscape, night, snow and already-saturated **real-photo calibration has not been performed**: the repository has no representative photo fixtures. `EnhancementQuality` thresholds are provisional (mean RGB difference >=1.5 from source, >=2.0 between styles; at most 8 percentage points additional highlight or shadow clipping relative to source). Synthetic fixtures establish deterministic behavior, not subjective quality. Review and tune these values on actual photos before claiming the visual-quality criterion complete.
- Provider acceptance of the generated conditional style schema and actual model output quality/latency still require a confirmed live request; no local preset fallback is used. A failed strict or rendered check gets at most one repair, then preserves the original with Retry.
- Test portrait/landscape orientation and full system process death on physical phones. Activity recreation and SavedStateHandle restoration are covered; process-kill recovery, TalkBack and storage-full error injection remain untested.
- Failed gallery writes delete their pending MediaStore entry; failed preview work deletes its private directory. These cleanup paths are implemented but have not been forced under a full-storage device condition.
- The user subsequently requested commit and push to the current branch on 2026-11-02. Branch rename and merge remain outside this task. T-15 remains active pending these acceptance checks and team review.

## T-17 camera preview and navigation fixes (#19) — 2026-11-01

Built on `fix/T-17-camera-preview-bugs` (from `main` at 6a3b0fb) with Gradle JDK 21 and run on the Medium Phone API 36 x86_64 emulator. Assisted by Anthropic Claude.

- `assembleDebug`, `testDebugUnitTest` (61 tests) and `lintDebug`: **Pass**.
- Black preview after the welcome page: reproduced on `main` with a fresh install. After the fix, a fresh install → welcome → Start with guidance shows a streaming preview at once.
- "Camera isn't available" after reopening: reproduced on `main` by exiting with Back and reopening. The log showed `IllegalStateException: Check failed` from the STARTED check in `startCamera`: a warm camera provider bound synchronously inside `onStart`. After the fix, two Back-exit/reopen rounds and one Home/reopen round all stream with no error.
- Back order: with the controls panel open, Back closes the panel and the app stays in front; with the score sheet expanded, Back collapses it; on the photo page, Back returns to the camera and keeps the photo.
- Settings → back arrow returns to a live preview.
- The score sheet, Retake, Enhance photo entry and toolbar symbols are unchanged from the T-13 design.
- Not verified: physical phones and the permission-denied path after these changes.
- 2026-11-16: merged `main` at 83d3d6f (T-15, T-16) into the branch; the merged build compiles. The checks above were not repeated after the merge.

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
