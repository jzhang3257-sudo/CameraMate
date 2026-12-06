# Testing

**Owns:** how each acceptance criterion is verified, and the latest results.
**Does not own:** the criteria themselves (see [spec.md](../spec.md)) or test commands (see [README](../README.md#checks)).

**Due:** M3 (started) · M4 (complete)

[Back to INDEX](../INDEX.md)

---

## Acceptance Criteria Verification

Refer to criteria by ID; do not restate them here. Every must-have criterion needs at least one entry. Unit tests use JUnit 4 on the JVM (`testDebugUnitTest`); instrumentation tests use AndroidX Test (`connectedDebugAndroidTest`). Details for each entry are in the [verification log](#verification-log-by-task) below.

| AC | Method | Test Name or Manual Steps | Last Result | Date |
|----|--------|---------------------------|-------------|------|
| AC-01 | Manual | Fresh install → first-use explanation → camera; check the explanation of guidance and image handling | Not run | — |
| AC-02 | Manual | Deny camera permission; check the recovery page and its options | Partial: the denied-permission page was shown on the emulator (T-13); the path was not rechecked after T-17 | 2026-10-31 |
| AC-03 | Manual | Open the camera after the welcome page and after a Back-exit/reopen; check the live preview and controls (T-17, rechecked under T-18) | Pass (emulator) | 2026-11-16 |
| AC-04 | Manual | Manual mode → Score this view; preview stays live, score appears (T-09 to T-11) | Pass (emulator) | 2026-10-31 |
| AC-05 | Unit | `ShotScoringTest` (score mapping, bands, Start here priority) | Pass | 2026-10-31 |
| AC-05 | Manual | Score card shows overall score, band, three dimension scores and one Start here line | Pass (emulator) | 2026-10-31 |
| AC-06 | Unit | `ShotScoringTest` (zoom/EV targets, unsupported controls) | Pass | 2026-10-31 |
| AC-07 | Manual | Fix it · +0.5 EV, then Undo fix (the zoom fix was covered only by unit tests; the emulator supports 1.0x only) | Pass (emulator) | 2026-10-31 |
| AC-07 | UI | `CameraControlTest.nonNeutralControlsReachTheLiveCamera` | Fail: timed out waiting for 2× zoom on the Pixel_10 emulator | 2026-11-02 |
| AC-08 | Manual | Live mode: refresh about every 3 s; no inference during a 10 s pause or 8 s in the background; Resume restarts | Pass (emulator) | 2026-10-31 |
| AC-09 | UI | `PhotoStorageTest` (save to MediaStore, original preserved) | Pass | 2026-11-02 |
| AC-09 | Manual | Capture → saved image with the viewfinder aspect ratio → Take another (T-06 subset; full save/retake not checked) | Partial | 2026-10-27 |
| AC-10 | UI | `PhotoImportTest` (import format and EXIF) | Pass | 2026-11-02 |
| AC-10, AC-11 | Manual | Capture → Score this photo: photo score with "Next time" advice, no Fix button, photo unchanged | Partial: picker-to-score journey not run | 2026-10-31 |
| AC-12 | Unit | `ShotScoringTest` (invalid model output) | Pass | 2026-10-31 |
| AC-12 | Manual | Force a model failure and check retry/return/continue | Not run | — |
| AC-13 | Manual | Switch Manual/Live and open/close Settings; check the camera mode and live preview are kept (T-06 demo scores; Settings back arrow under T-17) | Partial | 2026-11-01 |
| AC-14 | UI | `EnhancementFlowTest`, `ImagePipelineTest`, `PhotoStorageTest`, `PhotoImportTest` (15 tests with generated images and simulated responses) | Pass | 2026-11-02 |
| AC-14 | Unit | Backend `python -m unittest` (19 tests: style bounds, fields, duplicates, schema/prompt agreement) | Pass | 2026-11-02 |
| AC-14 | Manual | Real-photo quality calibration and a live provider request | Not run | — |
| AC-15 | Unit | `SpherePanoramaTest` (11 tests: sphere coverage, shot counts, FOV, pose/projection, capture gate, manifest) | Pass | 2026-11-16 |
| AC-15 | Manual | Emulator: 360° button, Start, auto-capture, Undo, leave dialog (Keep shooting / Discard / Keep and leave), Finish, Share ZIP | Pass (emulator) | 2026-11-17 |
| AC-15 | Manual | Phone: three living-room sets captured to completion | Pass | 2026-11-17 |
| AC-16 | Unit | `SphereStitcherTest` (8 tests: pose recovery to 0.3°, focal scale, gains, scene match without gaps, featureless scene, seams keep objects whole, XMP) | Pass | 2026-11-16 |
| AC-16 | Manual | Emulator: Make 360° photo → progress → preview → Save to Photos (4096 × 2048 with GPano) → Done | Pass (emulator; quality not judgeable, see Known Issues) | 2026-11-17 |
| AC-16 | Manual | Phone: stitch two new sets and inspect seams and brightness | Fail: eye level is whole, but the ceiling shows brightness patches, stepped seams and a hard line at the straight-up shot (before T-21) | 2026-11-17 |
| AC-16 | UI | `SphereBlendDeviceTest` (T-21, 3 tests on a synthetic room with a plain ceiling: ±25 % exposure per shot against the Kotlin blend; automatic exposure per shot beside a bright window; a set a fifth too dark is brightened) | Pass (emulator) | 2026-11-18 |
| AC-15, AC-16 | Manual | Phone: a set shot with exposure locked facing a window came out 2–3 stops dark and orange; T-21 removes the lock. Re-stitched on the emulator with `PanoramaRestitchTest`: brightened (gain 8), well aligned, still orange and noisy | Fail (before T-21's capture change) | 2026-11-18 |
| AC-15, AC-16 | Manual | Phone (iQOO Z1): capture and stitch a new set with automatic exposure per shot (T-21) | Partial: brightness and colour normal; seams around close objects still misaligned (parallax, see Known Issues) | 2026-11-18 |
| AC-16 | Unit | `SphereStitcherTest` (T-22, 3 more tests: robust rotation fit ignores stray matches; features line up a set whose sensor poses are up to 8° off and whose overlaps are too plain for pattern matching, to under 0.1°; a pair matched consistently but wrongly is rejected and the rest still line up) | Pass | 2026-11-19 |
| AC-15 | Unit | `SpherePanoramaTest` (T-22: turn angle between two poses; `shutterDelayMillis` and `turnBeforeShutterDeg` written only when the camera reported the start of the exposure) | Pass | 2026-11-19 |
| AC-16 | Manual | Emulator, `PanoramaRestitchTest` on the 2026-11-18 iQOO Z1 set, without features (as before T-22) and with them | Pass: with features the window frame, concrete pillar, washer and dryer and the desk line up where they were doubled or stepped; 16 pairs lined up from features with 0.30°–1.45° left (75th percentile, median 0.55°) | 2026-11-19 |
| AC-16 | Manual | Emulator, `PanoramaRestitchTest` on a set from a Samsung Galaxy S24 Ultra (older app), before and after T-22 | Partial: 15 pairs lined up from features with 0.10°–1.61° left; eye level is cleaner, but the window's top edge steps where the 45° ring above has no features (plain ceiling) | 2026-11-19 |
| AC-15, AC-16 | Manual | Phone (iQOO Z1): new set with T-22; check `shutterDelayMillis` and `turnBeforeShutterDeg` in `capture.json`, the pair report in `stitch.json` and the seams | Not run | — |
| AC-17 | Unit | `SphereViewTest` (5 tests: mesh layout, start view, drag direction and limits, motion mode, 2:1 check) | Pass | 2026-11-17 |
| AC-17 | Manual | Emulator: open a phone panorama, drag, look up, double tap, Move phone / Use touch, Back; Open 360° photo with a 360° photo and with a normal photo | Pass (emulator) | 2026-11-17 |
| AC-17 | Manual | Pinch zoom, motion mode on a phone, and View in 360° after a fresh stitch | Not run | — |
| AC-18 | Unit | `BeautifyAdviceTest`, `BeautifyAdviceClientTest`, `BeautifyPlanTest`, `SkinMaskTest`, `GuidedFilterTest`, `BeautifyCurvesTest`, `BeautifyQualityTest`, `FaceDetectionSpecTest`, `YuNetDecodeTest` | Pass (JVM) | 2026-11-18 |
| AC-18 | UI | `BeautifyFlowTest` (preview/full save/original unchanged, restore/clear, real YuNet load; GPU path on the arm64 emulator) | Pass (Pixel_10 API 37 emulator and CPH2647 phone) | 2026-11-18 |
| AC-18 | Manual | CPH2647 phone: paired buttons, imported portrait, no-face fallback, Balanced/Strong, before/after toggle, save, rotation, Enhance switch confirmation | Pass (partial) | 2026-11-18 |
| AC-18 | Manual | Live OpenRouter region plan on the user portrait (arm64 emulator): Balanced/Strong, background preserved, save 2502 ms | Pass (emulator) | 2026-11-19 |
| AC-18 | Manual | Real-phone live AI before/after/save (CPH2647) | Pass | 2026-11-19 |
| AC-18 | Manual | Backend `/v1/beautify-advice` | Not run | — |
| AC-18 | Manual | GPU path on the CPH2647 phone, x86_64 CPU fallback, deep/medium/light skin, backlight/warm/low light, glasses/multiple faces, 12 MP portrait save, TalkBack | Not run | — |
| AC-19 | Unit | `WalkThroughTest` (T-32, 6 tests: floor distance from the aim angle, steps and bearings, markers in each spot's photo, keeping the heading, tour JSON round trip, a spot outside the panorama folder refused) | Pass | 2026-11-19 |
| AC-19 | Manual | Emulator: a three-spot walk-through written from stitched sets; **Walk-throughs** lists it, the viewer shows an oval "Spot 2 · 2.0 m" on the floor, tapping it turns, zooms and fades into spot 2 | Pass (emulator; spots are from different rooms, so only the mechanics are checked) | 2026-11-19 |
| AC-19 | Manual | Phone (iQOO Z1): make a walk-through of three spots in one flat with **Walk to a next spot** and **Set spot**; check marker directions and distances and the steps | Not run | — |

*Method:* Unit · UI (automated) · Manual. Name the test framework in each test entry or in [design.md](../design.md#5-tech-stack).

## Quality Requirements Verification

| QR | How It Was Checked | Last Result | Date |
|----|--------------------|-------------|------|
| QR-01 | 360° capture and stitching on one team phone; camera, permission and recovery checks on the iQOO Z1, OnePlus 13R and Samsung S24 Ultra not yet done | Partial | 2026-11-17 |
| QR-02 | Live mode paused for 10 s and app in the background for 8 s; no inference events in logcat; Resume restarts sampling | Pass (emulator) | 2026-10-31 |
| QR-03 | TalkBack walkthrough | Not run | — |
| QR-04 | Enhancement cancellation, 401 without repair and source replacement keep the original (instrumentation); forced model failure and 360° stitch cancellation not run | Partial | 2026-11-02 |

## Devices and Configurations Tested

- Medium Phone emulator, API 36, x86_64, virtual-scene back camera (zoom 1.0x only); JDK 21 builds (T-06 to T-11, T-17).
- Pixel_10 emulator, Android 17 / API 37, arm64; Java 17 builds (T-15).
- CS407_Pixel10 emulator, API 37, x86_64, virtual-scene back camera; JDK 21 builds (T-18 to T-21). Its camera reports an 88° × 104° field of view, but its pictures span about 52° × 66°, so 360° stitch quality cannot be judged on it.
- vivo iQOO Z1 (V1986A, from the shots' EXIF) for 360° capture, stitching and saving (T-18, T-19, T-21), 2026-11-16 to 2026-11-18.
- Samsung Galaxy S24 Ultra (SM-S928U1, from the shots' EXIF): one 360° set taken with an app build from before T-22, re-stitched on the emulator (T-22), 2026-11-19.
- Samsung Galaxy S24 Ultra (SM-S928U1, Snapdragon 8 Gen 3, Adreno, Android 17), over USB: camera, Score, Back and Walk In training and viewing (T-36, T-37, T-38), 2026-12-05.
- OnePlus 13R for historical prototype testing before the import (see [code/README.md](../code/README.md#validation-and-limits)).

## Known Issues

- AC-16: before T-21, plain white ceilings on the phone showed blocky brightness patches and stepped seams, and the straight-up shot could meet the 45° ring along a hard line; see the T-19 log. T-21 addresses these with the OpenCV blend and automatic exposure; on the phone, brightness and colour are now normal. Seams were still misaligned after T-21. T-22 found the cause was mostly the recorded directions (2–6° off), not the phone moving, and lines shots up from matched features; where an overlap has no features (a plain ceiling) a seam can still step by a few degrees. Not yet tried on the phone.
- AC-16, AC-17: the CS407_Pixel10 emulator's camera reports the wrong field of view, so its 360° sets leave gaps and misalign; use a phone to judge quality.
- AC-07: `CameraControlTest.nonNeutralControlsReachTheLiveCamera` fails on the Pixel_10 emulator (2× zoom not reached).
- `DirectAiRequestTest.directCompositionUsesHttpsAndValidatesProviderEnvelope` fails in local runs ("Can't reach photo enhancement"); it needs network access.
- `detekt` and `ktlintCheck` report pre-existing issues in older files.
- Once, the main camera switched to the front camera after the controls panel was opened; not reproduced (T-18 log).
- Walk In: COLMAP can split a long video into several models when the camera turns quickly, and only the largest is trained. IMG_8726 (142 s, rooms) is kept at about two frames a second (at most 300 frames), and COLMAP placed 160 of them in three models; the trained room is blurred (6.8k splats at Quick). Keeping more frames for long videos may join them; not yet tried.
- Walk In: while the view is dragged, frames alternate between about 8 ms and 33 ms apart. Logged on the S24 Ultra: two frames in three redraw the model, each taking 28 to 46 ms on the CPU while it waits for the GPU, and the motion resolution swings between about 280 and 340 pixels wide instead of settling (T-37 phone log).

## Verification Log by Task

### T-23 AI Beautify (plan19's T-22) — 2026-11-18

Branch `feature/T-23-ai-beautify`, based on `main` at c223ab2. Assisted by DeepSeek.

- Scope: **AI Beautify** beside **AI Enhance**; an explicit upload confirmation sends one bounded preview to OpenRouter/Gemini for a strict **region plan** (`BeautifyAdvice`): full face polygon, 1–8 smoothing polygons with strength/feather/texture, 0–8 protect polygons (eyes/brows/lips/hair/glasses), 0–16 blemish boxes, and global whitening/lip/eye/blush/faceSlim/eyeEnlarge. The phone rasterizes the polygons with its skin/face masks and renders a guided-filter/LUT/makeup/detail-preserving result; the cloud never returns an edited image. **On-device only** keeps the GPUPixel/CPU path and uploads nothing.
- Contracts: `BeautifyAdviceTest` (valid round-trip, strict field/ranges, duplicate keys, polygon bounds, schema) and `BeautifyAdviceClientTest` (backend path, image/mode-only body, invalid advice rejected). The raw advice is capped at 32 KB; polygons at 32 points.
- `testDebugUnitTest`: **Pass**, 127 tests. `compileDebugKotlin`, `assembleDebug`, `lintDebug`: **Pass**, 0 lint errors and no new T-23 lint findings. The debug APK is about 78 MB because the GPUPixel fallback AAR remains; the AI path itself adds only Kotlin code and JSON.
- **Live OpenRouter region analysis** on the user's portrait (arm64 emulator, real key): Balanced produced `skinDifference 11.5`, `backgroundDifference 0.71`, `varianceRetention 0.83`, preview 679 ms; Strong produced `16.25`, `0.75`, `0.80`, preview 374 ms. The before/after UI showed even skin, preserved pores/eyes/background and no hard region line; Strong's 2048 save took 2502 ms and wrote a 1268 × 2048 `_beautified.jpg`.
- **Real phone (CPH2647, Snapdragon 8 Gen 3)** ran the same live flow: Balanced `skinDifference 11.7`, background 0.08, variance 0.82, preview 1824 ms; Strong 16.46, background 0.10, variance 0.77, preview 985 ms; Strong's 2048 save took 6656 ms and wrote a 1268 × 2048 `_beautified.jpg`. The user photo was uploaded only after the confirmation dialog; the before/after and saved image look natural with the background unchanged.
- The first live request returned HTTP 400 from Gemini: the strict schema with many numeric `minimum`/`maximum` bounds and array length limits was "too many states for serving". The schema now keeps only types/required fields; the local parser still enforces the 0..1/0..0.6 ranges, polygon/array caps and exact keys. This is the right split: provider gets a simple schema, the client is the strict gate.
- A broad AI `hair` protect rectangle initially cut a horizontal line across the forehead. The renderer now ignores protect regions named hair (skin probability already excludes hair), and the prompt asks for tight eye/brow/lip/glasses/nostril protect polygons; the live retest has no line.
- The earlier GPUPixel A1 path was also exercised on the CPH2647 phone (raw 2048 × 1268 GPU pass 47–109 ms, init 30–88 ms, `BeautifyFlowTest` 2/2); it is now the On-device only fallback, because its global blur lost detail.
- **Not yet run:** the backend `/v1/beautify-advice` endpoint, deep/medium/light skin under warm/cool/low light, glasses/multiple faces, a 12 MP portrait save, TalkBack, and the x86_64 CPU fallback. The real-phone live run and save are now done. These are the remaining gate items before Done.
- Privacy: the AI path uploads one preview after confirmation, unlike the on-device scoring/360° paths. `PhotoHandlingText` and the dialog state this; provider retention terms still need review.


Newest first. These are the detailed records behind the tables above.

### T-37 Walk In frame placement with COLMAP — 2026-12-06

The old video-to-dataset step placed each frame from the frames before it, with no bundle adjustment or loop closure, so camera paths drifted: against COLMAP on the same 300 backpack frames it was 3.5° off on median and up to 10°, and models came out blurred however long they trained. COLMAP 4.2.1 is now built for Android with the NDK (`code/walk-in/build-colmap.ps1`, `libwalkin_colmap.so` for arm64-v8a and x86_64) and places the frames on the device; the old step is removed. Settings: SIFT with 2,000 features a frame, sequential matching with 8 frames on either side plus frames 2, 4, 8, … away, loop detection with a vocabulary tree (every 10 frames, 20 candidates), incremental mapping with bundle adjustment on all cores, then undistortion to a pinhole camera. Frames are kept at 5 a second, fewer for a video over a minute so at most 300 remain, at 960 pixels on the long side.

- **Placement on the CS407_Pixel10 emulator (host GPU), in the app, Quick (600 steps).**

  | Video | Frames placed | Points | Mean reprojection | Features | Matching | Mapping | Undistort | Scan |
  |---|---|---|---|---|---|---|---|---|
  | IMG_8767 backpack (4K, 67 s) | 300 of 300 | 46,786 | 0.491 px | 36.4 s | 189.3 s | 289.5 s | 14.6 s | Scan 5, 53.8k splats |
  | IMG_8726 rooms (1080p, 142 s) | 160 of 300, largest of 3 models | 5,665 | 0.838 px | 13.9 s | 18.0 s | 36.0 s | 6.2 s | Scan 6, 6.8k splats |

  From picking the backpack video to the dataset took about 12.5 minutes, 530 s of it in COLMAP.
- **Sharpness.** Scan 5 shows the backpack's edges, seams and strap and the carpet's weave sharply; the same video through the old step (Scan 1) was a smear. The room (Scan 6) is still blurred; see Known Issues.
- **Starting view, level and Orbit.** After Train again of Scan 5 while Scan 1 was shown, the screen showed "Preparing the dataset…" with no old model, then the first photo; `view.txt` held that photo's pose (field of view 0.644 rad, from COLMAP's focal length), and `up.txt` and `pivot.txt` were written. Orbit kept the backpack in the middle with the carpet level.
- **Film again.** A 15 s video of a still scene ends with "Could not follow the camera through this video…" and adds no scan.
- **Build.** A fresh clone builds COLMAP and its dependencies for both ABIs in about 46 minutes; the checkout needs long paths (`core.longpaths`). `assembleDebug`, `testDebugUnitTest` and `lintDebug` pass.
- **Not yet run on a phone:** COLMAP time, memory and heat on the S24 Ultra are still to be measured.

### T-37 Walk In on the S24 Ultra — 2026-12-05

Assisted by Anthropic Claude. Build from `main` at f52a57d, installed over USB; steps driven and measured with adb (screenshots, logcat, `dumpsys`). Branch `fix/T-37-walkin-second-scan` for the fix below.

- **Camera.** Score took 0.75 to 1.0 s on the device (37 views). The Better frame box, the colour ring and the turn words appeared; after lining up, the view zoomed to 1.8× and scored again. The system log shows seven touch vibrations from CameraMate during one Score. Back from Your photo left the thumbnail beside the gallery button, and Back on the camera asked "Leave without saving?".
- **Video to scan.** A 151 MB room video filmed on the phone gave 170 placed frames (960 × 540) and 7,915 starting points.
- **Training.** Standard (2,500 steps) took 150 s and gave 12.2k splats; battery 36.0 to 38.7 °C, thermal status 2. Fine (6,000 steps) took 640 s and gave 26.9k splats, which stopped growing at step 4,500; battery up to 41.0 °C, thermal status 3. Quick (600 steps) took 40 s. No crash or ANR.
- **Viewing.** Dragging for 3 s gave about 44 fps on the Standard scan and 31 fps on the Fine scan, with no dropped frames (SurfaceFlinger timestats). Fine is sharper at the starting view than Standard, but both are still soft.
- **Second scan.** In the same Walk In session, a second New scan failed with "Cannot allocate new PointerPointer": JavaCPP refuses allocations once the process passes four times the Java heap (1,024 MB here), and the process held 1,082 MB after one training. `VideoDataset` now turns that limit off. With the fix, two Quick scans in a row both trained, the second starting with the process at 2.3 GB.
- **Memory.** The 2.3 GB came from a leak, measured with `dumpsys meminfo` on the Walk In process. Its native heap grew by about 540 MB in 2.5 minutes on the idle library screen, by about 210 MB during a 15 s drag, and by 0.6 to 1 GB with each Quick scan. After four scans it held 3.0 GB, reached 3.9 GB on the library screen and crashed with `ERROR_OUT_OF_HOST_MEMORY` in wgpu's `create_framebuffer`. Forcing a Java garbage collection freed under 1 MB. wgpu's Vulkan command encoders kept a framebuffer and a texture view for every frame they drew, because each new frame's surface texture has a new identity, and encoders are reused rather than dropped. The patch in `walk-in/wgpu-vulkan.patch` now frees them when the encoder is reset, after its commands have finished. Separately, leaving Walk In with Back did not end its process: GameActivity's `onDestroy` waits for the native loop, which winit never ends, so the memory stayed until Android killed the app. `WalkInActivity` now ends its process when it finishes.
- **After the fix.** Same phone, fresh start: the native heap stayed at 24 MB through 2.5 minutes on the library screen; after four Quick scans in a row it was 188, 211, 217 and 220 MB with the viewer open, 214 MB after a 15 s drag and 214 MB a minute later. Back then ended the Walk In process, and opening Walk In again started a new one with all scans listed. `assembleDebug`, `testDebugUnitTest` (237 tests, 0 failed) and `lintDebug` pass.
- **Train again.** It now asks for Quick, Standard or Fine, starting at the scan's own length. A finished scan keeps its model and snapshots in `previous/` while it trains again. On the phone, Scan 14 (Quick) trained again at Standard and was stopped at step 825: the dialog said the scan keeps its previous model, and Scan 14 went back to Quick, 600 steps, with its model file and ten snapshots unchanged. Trained again at Quick to the end, it got the new model and `previous/` was removed. Trained again at Standard and force-stopped at step 1,000, it was back to its previous model when Walk In reopened. Before, Train again reused the step count with no choice, and stopping it replaced the finished model with the partial one.
- **Native build from scratch.** With `code/.walk-in` deleted, `walk-in/build-native.ps1` in Windows PowerShell 5.1 failed twice, and both are fixed in the script. First, its `git ... 2>$null` checks threw on the first run, because Windows PowerShell turns redirected error output into an error that `$ErrorActionPreference = 'Stop'` raises. Second, `cargo fetch --target <android>` left out the Windows-only crates that build scripts and proc macros need on the host (`anstyle-wincon`), so the `--offline` build stopped. The script now runs those checks with errors allowed and fetches for every platform once, before patching. From a clean start it then fetched Brush 3edecbb and all dependencies, applied the three patches to fresh checkouts (wgpu-hal, cubecl and Brush, including `walk_jobs.rs`), and built both `libmain.so` files in 42 min. The patches are `w/lf attr/-text`. A second run cleaned nothing and took 3 min 43 s, rebuilding Brush's own crates for arm64 once; a third run took 11 s.
- **Train again on the CS407_Pixel10 emulator (host GPU), APK built from these libraries.** New scan took IMG_8726.MOV at Quick and gave Scan 4 (600 steps, 59 s). Its Train again sheet ("Train Scan 4 again") opened with Quick selected. Standard set `total=2500` and created `previous/` with `job.txt`, `model.ply` and ten snapshots. Stop on the library at step 215 asked "Stop training?" with "The scan keeps its previous model."; after Stop the library stayed on screen with Scan 4 in the viewer, the message read "Training stopped · previous model kept", `job.txt` was back to done, step 600, total 600, and `previous/` was gone. Enter then showed the Quick model. Trained again at Quick to the end, Scan 4 got a new `model.ply` (new checksum, 2,381 splats) and `previous/` was removed. Trained again at Standard and stopped with `am force-stop` at step 175, it was back to done, 600 steps and the same `model.ply` checksum when Walk In reopened, without `previous/`. Back on the library ended the `:walkin` process (`pidof` empty). No crash in logcat. The emulator says nothing about speed or memory; the restored model after Stop has not been seen on a phone.
- **Checks.** `assembleDebug`, `testDebugUnitTest` (rerun: 237 tests, 0 failed) and `lintDebug` (0 errors) pass.
- **Back button on the library.** On the phone, Walk In's library had no way back to the camera: the back gesture did not leave it, while on the emulator it did. The library now has a back button beside the title. On the emulator it returned to the camera and ended the `:walkin` process. During training it first asked "Leave Walk In?" ("The scan keeps its previous model."), and Stop and leave returned to the camera with Scan 4 back at done, 600 steps. Not yet tried on the phone. `build-native.ps1` also stopped on Cargo's warnings when its output was redirected to a file; its commands now fail only on their exit code.
- **Opening and leaving Walk In.** Walk In starts its own process, so Android showed a plain splash screen first: on the emulator, about 160 ms of white, then the grey window, then black until the first frame, before the library appeared at once. The splash screen now has Walk In's background and its turning colour ring; a cover with the same ring stays over the surface until native code draws, and its first frame starts from that ring, which widens and fades while the library comes up. The camera fades and sinks back as Walk In comes forward, and the reverse on leaving. Recorded with `screenrecord` on the CS407_Pixel10 emulator: no white or black frame on the way in, the ring stayed in the same place from splash to library, and leaving faded back to the camera with the `:walkin` process ended. `assembleDebug`, `testDebugUnitTest` (237 tests, 0 failed) and `lintDebug` (0 errors) pass. Not yet seen on the phone.
- **Slower opening and leaving.** Both were too quick to see. Opening now holds the ring with the name "Walk In" under it for about a second before the ring widens with two echo rings and the library comes up (about 1.9 s in Walk In, after a 520 ms fade from the camera). Leaving dims the library while the ring closes in, holds the ring and name, then fades back to the camera over 700 ms (about 2.7 s in all). Recorded on the CS407_Pixel10 emulator and checked frame by frame: every stage is visible, no white or black frame, and the `:walkin` process ended after leaving. Back during the closing animation is ignored, so it cannot be cut short or started twice. `assembleDebug`, `testDebugUnitTest` (237 tests, 0 failed) and `lintDebug` (0 errors) pass.
- **Orbit around the scanned object.** Orbit turned around a point a fixed 5 units in front of the starting view, which on the backpack video (IMG_8767, 4K, 67 s, walking once around a backpack on a carpet) was empty space about halfway to the backpack: dragging swung the view off the model and pinching in stopped there. Walk In now saves, when training starts, the point closest to every training camera's line of sight (`pivot.txt`, model coordinates), and Orbit turns to face it, orbits around it, and pinches towards it. Scans trained before this, imported models, and videos whose cameras do not look at one place use the middle of the model instead. Pinching now changes the distance by the change in finger spread (it was about twice that), between 4% and 4 times the starting distance. On the CS407_Pixel10 emulator, after training the backpack scan again: `pivot.txt` matched the point computed from the dataset's cameras offline; five drags kept the backpack in the middle of the view; pinching out stopped at 4 times the distance, and pinching in reached the backpack. Once, a simulated pinch was followed by "View reset"; six more pinches did not repeat it.
- **Level models.** A model's axes are the video's first frame, which is rarely level: on the backpack scan the model's vertical was 58° from the carpet, so Walk and Orbit showed the carpet slanted and orbiting swung below it. When training starts, Walk In now saves which way is up (`up.txt`): the normal of the plane the camera path lies in, turned to agree with the cameras' own up, or the cameras' averaged up when the path is not planar. The model is turned to stand on it when it opens and while it trains; turning the camera to the pivot keeps its roll. On the backpack scan the saved up was 5° from the carpet's plane fitted to the dataset's points (the averaged up was 8°). After training again on the emulator, Orbit showed the carpet level and the backpack in the middle through five drags, with the water bottle coming round on both sides. Scans trained before keep their old axes until they are trained again.
- **Custom training length.** New scan and Train again add **Custom** under Quick, Standard and Fine, with a slider from 100 to 30,000 steps (rounded to tens below 1,000 and hundreds above). The splat limit follows the presets and grows more slowly past Fine, up to 250k at 30,000 steps. On the emulator: dragging the slider showed 640 steps and "up to 60k splats", and Train again with 640 steps finished with 45.6k splats in 73 s. The dialog scrolls when four choices and the slider do not fit.
- **Why scans look blurry.** Compared with COLMAP run on a desktop on the same 300 backpack frames (all placed, 0.40 px mean reprojection error), the video-to-dataset step's poses were off by 3.5° in rotation on median (9.7° at the 90th percentile, about 48 and 136 px at 960 px wide) and by 8% of the orbit radius in position (up to 30%), and its assumed 66° field of view was 61.6°. Trained with the COLMAP poses at the same 640 steps, the backpack's edges, seams and strap and the carpet's weave came out sharp where the app's own dataset gave a smear; Scan 3, the app's dataset trained to 8,000 steps (158.3k splats), was sharper only on the carpet. IMG_8726 (1080p, 142 s, rooms) lost the camera at 7.4 s, where the video turns on the spot towards the kitchen, and placed 87 of 712 frames. Training also uses at most 640 pixels on the long side of each frame.
- **Level, pivot and starting view, revised.** Simulated on 11 kinds of capture, the level from the plane of the camera path was 20° off on a climbing 115° arc and 10° on a 90° pan in place, and it was 13° off on the room walk, whose path is almost a line. The level now comes from the cameras' right axes, which stay horizontal unless the phone is rolled (within 2° on every simulated capture that turns), or, for a video that keeps one heading, from the walking direction or the averaged up; it is then snapped to the largest plane in the dataset's points (RANSAC) when that plane is within 15°, which finds floors and table tops. A video that keeps one heading with no floor in view can still tilt (14° to 31° when walking sideways along a wall, simulated). The pivot now needs 60% of the cameras to look within 25° of it: a 90° pan in place passed the old test (60% with the point ahead) with the pivot at the camera. Without a pivot, Orbit turns around the splats in a 7° cone at the middle of the screen (median depth) instead of the middle of the model. Scans started while another scan was shown (Scan 3, Scan 4) saved the viewer's default camera as their starting view: starting the process reset the camera while the scene still held the old model, so Walk started and saved that camera before the first photo loaded. Opening or training a scan now clears the scene at once, and the starting view is saved when the dataset arrives. On the CS407_Pixel10 emulator: after Train again, `up.txt` for Backpack COLMAP and Scan 1 matched the carpet plane fitted offline, (-0.213, 0.366, -0.906) and (0.080, -0.538, -0.839); the backpack stayed in the middle through three drags with the carpet level; with Scan 1 shown, Train again of another scan showed "Preparing the dataset…" and then its first photo, and its `view.txt` held that photo's pose; Scan 2 in Orbit turned around the table in the middle of the screen; pinch zoom reached both limits, and Walk worked. `assembleDebug`, `testDebugUnitTest` and `lintDebug` pass. Not yet run on a phone.

### T-36 app polish — 2026-12-05

Assisted by Anthropic Claude. Branch `feature/T-36-app-polish` from `main` at 950d7ee.

- **Composition guide.** `ComposeGuideTest.approachStagesFollowTheBoxTowardsTheCross` covers the three approach stages. On the CS407_Pixel10 emulator, Score drew the Better frame box with the thicker stroke and its fade-in; the ring pulses and the zoom-in after lining up were unchanged. The emulator has no vibration motor, so the ticks (box shown, ring reached, lined up, zoom done) must be felt on a phone.
- **Back keeps the photo.** On the emulator: shutter → Your photo → Back returned to the camera with the photo's thumbnail beside the gallery button; tapping it reopened the same photo, "Not saved". Retake left the thumbnail in place and tapping it resumed the photo. Back on the camera with an unsaved photo asked "Leave without saving?" with Open photo, Stay and Leave. Back on AI Enhance and AI Beautify now does what their ‹ does (back to the camera, edits kept) instead of dropping the photo; not run on the emulator because both need the cloud services.
- **Storage.** Working copies under `files/shots/` other than the photo on screen and the one behind the thumbnail are deleted when a photo is taken or chosen and when the app starts. The on-device Gemma model is released once no CameraMate screen is visible.
- **Storage, checked.** After four photos taken with Retake between them, `files/shots/` held two folders.
- **Unused resources and draw allocations.** Removed 17 strings lint reported as unused (old Score, preview and control labels) and the density bitmap launcher icons, which the adaptive icon in `mipmap-anydpi` replaces on every supported Android version. The four `beautify_cloud_*` strings stay with the unwired AI advice path in `SessionViewModel.beautifyWithAdvice`. The moving film grain now reuses one shader instead of creating one every 42 ms frame; the Score toggle arrow and the tour markers reuse their path and oval.
- **Checks.** `testDebugUnitTest`: **Pass**, 228 tests. `lintDebug`: **Pass** after rewriting the `camera_action_pages` call, which lint misread as a String argument. `ktlintCheck` and `detekt` still fail on existing issues in older files (see Known Issues); T-36 removed three unused private functions and kept its own functions under the detekt length limit. After merging `main` with T-37 and T-38, `assembleDebug`, `testDebugUnitTest` (237 tests) and `lintDebug` pass.

### T-37 Walk In — 2026-12-05

Assisted by OpenAI Codex and Anthropic Claude. Branch `feature/walk-in` from `main` at 950d7ee. Build and use: [code/walk-in/README.md](../code/walk-in/README.md).

- **Video to scan, on the CS407_Pixel10 emulator.** New scan took the iPhone video IMG_8726.MOV (HEVC 10-bit, Dolby Vision); the emulator's decoders refused it and FFmpeg decoded it. 87 of about 710 frames were placed, giving 2,090 starting points, and the scan trained.
- **Training.** With the host GPU, 2,500 steps took a few minutes and gave Scan 2 (41.0k splats). With `-gpu swiftshader` (Vulkan on the CPU) Walk In switches to its reduced settings and stops after 40 steps.
- **Viewing, host GPU (RTX 5070 Laptop).** Scan 2 opened in about 5 s. Dragging to look for 3 s gave 63 frames in 1.94 s on the Walk In surface (about 33 fps, slowest frame 61 ms; SurfaceFlinger latency).
- **Rendering load.** During training and streamed loading the view redraws at most twice a second. While the view moves and frames come slower than 24 a second, it renders at down to half size, and renders sharp again once the view stops.
- **16 KB pages.** OpenCV for Walk In moved from 4.10.0 to 4.14.0, whose `libopencv_java4.so` and `libc++_shared.so` are 16 KB aligned. All 50 native libraries in the debug APK have 16 KB LOAD alignment (checked from their ELF headers).
- **Not yet run:** any phone. Training time, heat and GPU driver behaviour must be measured on the OnePlus 13R or S24 Ultra (Snapdragon 8 Gen 3). The iQOO Z1 (Android 12) is below the Android 13 requirement, so Walk In is expected to show as unavailable there. The training-time preview refresh was not run on the emulator.

### T-32 walk-through of several 360° spots — 2026-11-19

Assisted by Anthropic Claude. Branch `feature/T-25-walk-through` from `feature/T-22-feature-alignment`.

- **Emulator.** A `tour.json` with three spots pointing at sets already stitched on the emulator (the 2026-11-19 S24 set, the 2026-11-18 iQOO set and a T-21 test set, placed 2 m and 1.9 m apart) was copied into `files/tours/`. **Walk-throughs** on the 360° screen listed it as "Nov 19, 2026 6:00 PM · 3 spots". The viewer opened spot 1 with an oval on the floor labelled "Spot 2 · 2.0 m" in the direction set; tapping it turned, zoomed and cross-faded into spot 2, and the title changed to "spot 2 of 3". No crash in logcat.
- **Not tested:** making a walk-through with the capture screen (Walk to a next spot, Set spot), which needs complete sets and so a phone; whether the rotation sensor keeps its heading between spots on the iQOO Z1.
- **Checks.** `testDebugUnitTest`: 100 of 101 pass; the failure is the existing `DirectAiRequestTest`. `ktlintCheck`: no new findings.

### T-22 feature alignment of 360° shots — 2026-11-19

Assisted by Anthropic Claude. Branch `feature/T-22-feature-alignment` from `docs/plan-t21-done` (the contents of !24).

- **Cause.** SIFT matching on a desktop (no use of the sensor directions) of the 2026-11-18 iQOO Z1 set and a 2026-11-19 Galaxy S24 Ultra set: fitting each neighbouring pair with a rotation alone leaves 0.05°–0.5° (median), so the phone barely moved between shots. The recorded directions between the same pairs were 1.5°–6.6° off (up to 10.6° on the iQOO set). A first T-22 attempt, a parallax check before each shot, matched features only within 5° of where those directions put them and so measured mismatches (about 3° on every pair); it was dropped before review.
- **What changed.** SIFT features in each shot on the phone; matching among features in the overlap with a wide margin; a robust rotation per pair; a bundle adjustment of all shots' rotations with a narrowing soft-L1 loss; pairs still more than 2° apart afterwards rejected. Pattern matching stays for pairs without features. The pose of each new shot is read when the exposure starts, and the vibration comes then.
- **Tried and dropped.** Averaging per-pair rotations (pair residuals stayed around 1° and a few wrong pairs pulled shots up to 18° off); a strong pull towards the sensor's tilt (many correct pairs then disagreed by 5°–9°, so the recorded tilt is off too).
- **iQOO Z1 set (2026-11-18), on the emulator.** Without features (as before): 46 of 90 pairs pattern-matched, focal scale 1.08. With features: 16 pairs from features with 0.30°–1.45° left (75th percentile; median of the pairs 0.55°), 19 pattern pairs, 10 rejected (floor and moving people), focal scale 1.027, 28 s. The window frame, pillar, washer and dryer and desk are single where they were doubled or stepped.
- **Galaxy S24 Ultra set (2026-11-19, older app), on the emulator.** 15 pairs from features with 0.10°–1.61° left, 14 pattern pairs, 6 rejected (wood floor and the user's legs at the bottom), 29 s. Eye level is cleaner; the 45° ring above has no features (a plain ceiling, 0–6 SIFT matches even at full resolution), so the window's top edge still steps where those shots meet.
- **Checks.** `testDebugUnitTest`: 94 of 95 pass; the failure is the existing `DirectAiRequestTest`. `ktlintCheck`: no new findings.
- **Not yet tested:** a set taken on the phone with T-22 (how long the shutter takes after the trigger and how far the phone turns meanwhile, which `capture.json` now records), and whether reading the pose at the exposure brings the plain-ceiling seams closer.

### T-21 OpenCV exposure, seams and blending — 2026-11-18

Assisted by Anthropic Claude. Branch `fix/T-21-opencv-stitching` from `main` at 714e987.

- **Why.** The second phone test (T-19) still showed patches and stepped seams on the plain white ceiling and a hard line at the straight-up shot. The Kotlin gains came only from matched overlaps, which a plain ceiling does not have.
- **Change.** After the Kotlin pose and focal alignment, `libcameramate_stitch.so` runs OpenCV's `ChannelsCompensator`, `GraphCutSeamFinder` (colour and gradient cost) and `MultiBandBlender` (7 bands); see design.md, stitching step 8. The library is linked statically from the OpenCV 4.14.0 Android SDK. The Maven AAR was tried first, but its library does not contain the stitching module.
- **Build.** Debug APK 69 MB (53 MB before); `libcameramate_stitch.so` is 3.9 MB for arm64-v8a and 20 MB for x86_64.
- **First attempt failed, then fixed.** Pixels outside each shot's frame were set to black. On the emulator this gave dark rims, halos and hard steps along frame edges: the worst ceiling step was 59 (luminance of neighbouring 8-pixel blocks), against 19 for the Kotlin blend. Mirroring the picture past the frame edge, as OpenCV's own pipeline does, fixed it.
- **Exposure choice.** In a desktop copy of the pipeline (Python OpenCV 5.0) on the same scene, the ceiling's column-brightness spread was 14 % with gains per 64-pixel block, 6.6 % with one gain per channel and 3.2 % with one gain per channel and three feeds. The scene's own gradient spreads about 3 %.
- **`SphereBlendDeviceTest` on CS407_Pixel10 (API 37, x86_64), 2026-11-18: pass.** The scene is 22 shots of a room (textured walls and floor, plain ceiling above 35°) at 480 × 640, each with a random exposure of 0.75–1.25×, written as JPEGs with `capture.json` and stitched by `PanoramaStitching.stitch`:
  - `stitch.json` reports `"blender": "opencv"`; there are no grey (uncovered) pixels.
  - Worst ceiling step: 1.2 with OpenCV, 19.3 with the Kotlin blend of the same shots.
  - Ceiling spread: 3.8 % with OpenCV, 3.6 % with the Kotlin blend; the Kotlin gains are good on this scene because its walls match.
  - Across the 360° wrap, the step between the first and last 8-pixel columns is 8, below the wall texture's own neighbouring steps (14).
  - The whole stitch took 37 s on the emulator.
- **Checks.** `testDebugUnitTest`: 90 of 91 pass; `DirectAiRequestTest.directCompositionUsesHttpsAndValidatesProviderEnvelope` fails with "Can't reach photo enhancement". It tests the AI enhancement client, which T-21 does not touch, and fails the same way on `main` (714e987). ktlint reports nothing in the files T-21 adds or changes; the remaining ktlint and detekt findings are in files T-21 does not change, except detekt's existing complexity warning on `PanoramaStitching.decodeUpright`.
- **Phone set, 2026-11-18 (`20261118-162352`, 28 shots, 3000 × 4000).** The result was dark although the room was bright. The shots themselves were dark: Start faced a window at dusk, so the lock fixed 1/120 s at ISO 173 (identical in every shot's EXIF). The window shot averaged 119 of 255 and the room shots 16–70, with an orange cast from the white balance locked on daylight. Stitching did not darken anything.
- **Capture change.** The 360° camera no longer locks exposure and white balance; each shot is exposed like a normal photo (spec AC-15 updated). A first idea, an exposure bias before the lock when the Start view is bright, was dropped in favour of matching the normal camera.
- **Auto exposure after blending** (design.md, step 8) lifts a dark sphere towards mid-grey, at most 8×.
- **`SphereBlendDeviceTest`, 3 tests on CS407_Pixel10, 2026-11-18: pass.**
  - Uneven exposure (as above): ceiling step 1.2, spread 3.8 %, no gaps, `exposureGain` 1.
  - Bright window and automatic exposure per shot (each shot's mean brought to mid-grey, 0.63–1.49×): ceiling step 1.4, spread 4.9 %, eye-level median 111, `exposureGain` 1.
  - A fifth of the light in every shot: `exposureGain` 4.9, eye-level median 118. (A first version scaled gamma-encoded values by 0.2, a 35× loss, and reached only 58 at the 8× cap.)
- **`PanoramaRestitchTest`** (new; runs only with `-e restitchDir <folder>`) re-stitched the phone set on the emulator in 34 s: OpenCV blend, `exposureGain` 8 (the cap), focal scale 1.08, 46 of 90 pairs matched, largest correction 9.4°. Alignment and seams look right; the result is still orange and noisy, because the shots were locked dark. The photographer's feet show at the bottom.
- `SpherePanoramaTest` (11) and `SphereStitcherTest` (8) pass.
- **Phone set with automatic exposure, 2026-11-18 (iQOO Z1).** Brightness and colour were normal, unlike the locked set. Stitching was still poor around close objects. The set was not exported, so `exposureGain` and the stitch time were not recorded.
- **Not yet tested:** stitch time and native memory on the phone, and Cancel during the native step.

### T-20 in-app 360° viewer — 2026-11-16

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

### T-19 stitch seams — 2026-11-16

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

### T-18 guided spherical panorama capture — 2026-11-16

Assisted by Anthropic Claude. Branch `feature/T-18-sphere-panorama-capture` from `main` at 83d3d6f.

- Shot-plan coverage was checked with an independent Python model of the same plan: on a 3° grid, the whole sphere is covered even with every frame shrunk to 85 % of its FOV. Shot counts: 55 for a 40° × 52° lens, 29 for 50° × 64°, 26 for 56° × 72°, 19 for 85° × 105° ultra-wide. `SpherePanoramaTest` repeats this check in Kotlin, along with FOV, pose/projection, capture-gate and manifest tests.
- `installDebug testDebugUnitTest` with JDK 21 (Android Studio's bundled JDK 25 is rejected by this Gradle setup): build and install **pass**; 78 unit tests, 77 pass, including all 11 `SpherePanoramaTest` tests. The one failure is the existing `DirectAiRequestTest.directCompositionUsesHttpsAndValidatesProviderEnvelope` ("Can't reach photo enhancement"); T-18 does not touch that code. `lintDebug`: 0 errors; see the lint entry below.
- CS407_Pixel10 emulator (API 37, virtual-scene back camera), 2026-11-17: the **360°** button appears in Camera controls and opens the capture screen. Start produced an 18-shot plan; the emulator reports an 88° × 104° FOV, zoom 1.0, and no AE/AWB lock, and the lock warning was shown. Auto-capture fired for the horizon, the 45° downward ring and the straight-up shot, each driven by `adb emu sensor set acceleration`. The counter, captured dots, `shot_NN.jpg` files and `capture.json` updated correctly. Yaw could not be driven from the console (injected gyroscope values are overridden), so turning left and right still needs the Virtual sensors panel or a phone. Two layout bugs were found and fixed: the bottom buttons were clipped (a top margin was applied twice under centred gravity), and disabled buttons looked enabled.
- 2026-11-16: merged `fix/T-17-camera-preview-bugs` (16cbda1) into this branch with no conflicts. `installDebug testDebugUnitTest` again: build and install **pass**, 77 of 78 tests pass (same `DirectAiRequestTest` failure). On the Pixel 10 emulator: the main screen opens straight to a live back-camera preview with no "Camera isn't available"; ☷ → 360° → Back returns to a live back-camera preview (camera 10, the virtual scene); with the controls panel open, Back closes only the panel; exiting with Back and reopening twice streams with no camera error.
- Once during this run, before 360° was opened, the main screen switched to the front camera (camera 1) right after the controls panel was opened. It did not happen again in a cold-start repeat, and the earlier step was preceded by an `adb monkey` launch that injects a random event, so the cause is unconfirmed.
- `lintDebug` (2026-11-16): 0 errors. T-18 had 4 warnings: two `PluralsCandidate` warnings, fixed by turning the "N shots" messages into plurals, and two warnings for the 360° screen's portrait lock (`LockedOrientationActivity`, `DiscouragedApi`). The lock is kept on purpose (see design.md) and suppressed with a comment. Total warnings dropped from 57 to 53; the rest are in older code.
- Emulator flow checks after the lint fix (pose set by injecting acceleration, so only targets at the start yaw can be reached): Start takes the horizon shot automatically; tilting 45° down takes the next one (2 / 18). **Undo** returns to 1 / 18 and deletes `shot_11.jpg`. Back and ‹ both open the leave dialog, which reads "1 of 18 shots taken." **Keep shooting** stays on the screen. **Discard** deletes the set folder and returns to a live back-camera preview. **Keep and leave** keeps the folder with `complete: false` and returns to a live back-camera preview. The front-camera switch noted above did not recur in five more openings of the controls panel.
- Finish and Share ZIP on the emulator: the user turned the emulated phone with Extended controls → Virtual sensors → Device Pose for 16 shots. The straight-up and straight-down shots were then completed by injecting acceleration, because the Device Pose sliders stop at about 80° pitch. Finish opened the dialog; Share ZIP opened the system share sheet with `<id>.zip`.

#### Stitching on the phone (AC-16), 2026-11-16

- `SphereStitcherTest` (7 tests) renders synthetic spheres through the planned poses. Poses disturbed by up to 2° are recovered to within 0.3°; a field of view recorded 6 % too wide is found as 1.06 ± 0.015; a 25 % brighter shot gets a gain of 0.8 ± 0.05; the stitched image matches the scene (mean error < 6 levels) with no gaps; a featureless scene keeps the sensor poses; the GPano XMP is written and read back. The full suite runs 85 tests and 84 pass; the one failure is the existing `DirectAiRequestTest`. `lintDebug`: 0 errors, 53 warnings, none in T-18 code.
- On the Pixel 10 emulator: Finish → **Make 360° photo** showed progress and then the flat preview. The stitch took 25.4 s for 18 shots at 4096 × 2048. **Save to Photos** created `Pictures/CameraMate/CameraMate_360_<id>.jpg` (4096 × 2048, GPano `ProjectionType=equirectangular` present), and the button changed to "Saved to Photos". **Done** returned to a live back-camera preview. No crash.
- **The emulator cannot judge stitch quality.** Its virtual-scene camera reports a 2.56 × 1.92 mm sensor with a 1.0 mm lens (88° × 104°), but feature matching between its shots (OpenCV, offline) shows the pictures span about 52° × 66°. The plan is therefore made for the wrong lens, and neighbouring horizon shots do not overlap. Sensor and image rotations also disagree by up to 7°, and injected poses do not turn the virtual scene, so the two pole shots show the same view. The stitcher matched only 8 of 82 pairs, kept mostly sensor poses, and the result shows the room's layout with visible misalignment.
- **Not yet tested:** stitch quality, time and memory on a real phone, and opening the saved photo in Google Photos' 360° viewer.
- **Not yet tested on a device:** auto-capture feel and thresholds, AE/AWB lock behaviour, the minimum zoom ratio on the iQOO Z1, OnePlus 13R and S24 Ultra, return to the main camera after Finish, ZIP sharing, and stitching quality of the captured sets.

### T-15 three-style enhancement — 2026-11-02

Implemented with OpenAI Codex assistance. Validation uses Java 17 and the existing Pixel_10 arm64 emulator (Android 17 / API 37); no physical phone is attached. No real photo or paid cloud request was sent during these tests.

- `./gradlew assembleDebug testDebugUnitTest lintDebug`: **PASS**, 67 JVM unit tests. Initial Java 25 attempt failed before compilation; Java 17 resolves it. Lint dependencies were fetched because they were absent from the offline cache.
- `python3 -m unittest discover -s backend`: **PASS**, 19 tests. Covers all style bounds (inclusive endpoints and out-of-range rejection), exact fields/types, duplicates, schema snapshot/prompt agreement and unchanged Compose validation.
- Photo instrumentation: **PASS**, 15 tests in EnhancementFlowTest, ImagePipelineTest, PhotoStorageTest and PhotoImportTest. These use real Android decoding/rendering/MediaStore and deterministic generated gradient fixtures, with simulated HTTP responses. Covers one repair maximum, duplicate request/save suppression, 401 without repair, cancellation/source replacement, four-image expansion/return, scroll state, retained selection and missing-file recovery, per-style saved state, full-size export bytes, original preservation, import format/EXIF and both captured/imported page states across Activity recreation. The final full-page check confirms bitmaps are attached and displayed, exercises Take another without another AI request, and covers result restoration without camera permission. An actual recovery bug found here was fixed: the permission page no longer covers an existing enhancement after Activity recreation. Comparison/expanded screenshots were inspected with generated gradient images; aspect ratio and viewport placement are preserved.
- Full instrumentation suite initially ran 14 tests: 13 passed; existing `CameraControlTest.nonNeutralControlsReachTheLiveCamera` failed waiting 5 seconds for 2× zoom on this emulator. The camera code was not modified. This remains a failed camera-control regression check, not a passing result; verify on a device supporting the requested controls.
- AI Compose and scoring model/geometry contracts pass their JVM regression tests. A real Compose service request, real shutter-to-enhance capture and picker-to-enhance user journeys were not exercised end-to-end. The two page states are tested with generated source files; existing import and rendering tests separately pass.
- Memory is bounded by four <=720-edge comparison bitmaps (at most ~7.9 MiB for square ARGB images), shared by the expanded view. Quality analysis uses <=256-edge arrays. The prior single-photo bitmap cache is cleared when comparison starts; full-size rendering (<=2048 edge) happens only on save. No device heap/low-memory profiling was performed.

#### Remaining acceptance work / limits

- Portrait, landscape, night, snow and already-saturated **real-photo calibration has not been performed**: the repository has no representative photo fixtures. `EnhancementQuality` thresholds are provisional (mean RGB difference >=1.5 from source, >=2.0 between styles; at most 8 percentage points additional highlight or shadow clipping relative to source). Synthetic fixtures establish deterministic behavior, not subjective quality. Review and tune these values on actual photos before claiming the visual-quality criterion complete.
- Provider acceptance of the generated conditional style schema and actual model output quality/latency still require a confirmed live request; no local preset fallback is used. A failed strict or rendered check gets at most one repair, then preserves the original with Retry.
- Test portrait/landscape orientation and full system process death on physical phones. Activity recreation and SavedStateHandle restoration are covered; process-kill recovery, TalkBack and storage-full error injection remain untested.
- Failed gallery writes delete their pending MediaStore entry; failed preview work deletes its private directory. These cleanup paths are implemented but have not been forced under a full-storage device condition.
- The user subsequently requested commit and push to the current branch on 2026-11-02. Branch rename and merge remain outside this task. T-15 remains active pending these acceptance checks and team review. (T-15 was later merged as !16 on 2026-11-09.)

### T-17 camera preview and navigation fixes (#19) — 2026-11-01

Built on `fix/T-17-camera-preview-bugs` (from `main` at 6a3b0fb) with Gradle JDK 21 and run on the Medium Phone API 36 x86_64 emulator. Assisted by Anthropic Claude.

- `assembleDebug`, `testDebugUnitTest` (61 tests) and `lintDebug`: **Pass**.
- Black preview after the welcome page: reproduced on `main` with a fresh install. After the fix, a fresh install → welcome → Start with guidance shows a streaming preview at once.
- "Camera isn't available" after reopening: reproduced on `main` by exiting with Back and reopening. The log showed `IllegalStateException: Check failed` from the STARTED check in `startCamera`: a warm camera provider bound synchronously inside `onStart`. After the fix, two Back-exit/reopen rounds and one Home/reopen round all stream with no error.
- Back order: with the controls panel open, Back closes the panel and the app stays in front; with the score sheet expanded, Back collapses it; on the photo page, Back returns to the camera and keeps the photo.
- Settings → back arrow returns to a live preview.
- The score sheet, Retake, Enhance photo entry and toolbar symbols are unchanged from the T-13 design.
- Not verified: physical phones and the permission-denied path after these changes.
- 2026-11-16: merged `main` at 83d3d6f (T-15, T-16) into the branch; the merged build compiles. The checks above were not repeated after the merge.

### T-09 to T-11 on-device scoring and Fix it — 2026-10-31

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

### T-08 local history and AI Compose — 2026-10-30

- The user reports running the updated app without an obvious problem. Specific database persistence, camera controls, and cloud request results were not supplied and are not claimed as verified.
- An earlier Room-only Android Studio `:app:assembleDebug` build succeeded before the subsequent cloud and UI changes.
- A later CLI build and unit-test attempt stopped before compilation because Gradle could not establish a loopback connection.
- Still to verify: a manual or photo demo score persists across restart; AI Compose confirms before sending, cancellation sends nothing, and a configured service returns and applies a valid plan. Capture remains app-private until the user saves to Photos; enhancement is unavailable.
- A separate gallery or backup application may synchronize photos saved to the device gallery according to its settings.

### T-05 migration status

No fresh build, automated tests or device checks were performed for this migration. Historical prototype verification is recorded in [code/README.md](../code/README.md#validation-and-limits); it does not establish that the migrated branch passes.

### T-06 UI checks — 2026-10-27

Checked on the Medium Phone API 36 emulator with JDK 21. The debug build and installation succeeded in Android Studio.

- Mock AC-05 presentation: randomized scores render in the translucent card; Details expands and collapses. No real analysis was verified.
- AC-03 presentation subset: only one live-camera action button is visible per page; left/right swipes work and generating a score preserves its action page. The filled preview has no letterbox bars, camera controls use a translucent gradient, and status fits on one line with full details available by tapping it. Near-top tap focus reported `focused`.
- AC-09 regression subset: capture saved an image using the viewfinder aspect ratio, and Take another returned to the live preview. This does not verify the complete AC-09 save/retake specification.
- Camera-mode demonstration: Manual/Live controls appear before capture. Manual generates one sample score when requested. Live updates randomized sample scores about every three seconds; Pause retained all four displayed values across a wait longer than two update intervals, and Resume generated a fresh result. These are UI demonstrations, not real inference or completed AC-08 coverage.
- Source navigation: capturing from Live opens Original with Live camera available separately from the guidance modes. A requested photo score stayed unchanged across a Live update interval. Returning through Live camera restored the selected Live mode; switching to Manual cleared the camera score and enabled Score this view. Photo operations remain separate swipe pages, and the enhancement page displays its AI upload notice. Enhanced-image comparison was not exercised.

### T-07 package organization — 2026-10-29

- Android Studio `:app:assembleDebug`: **Pass** on Medium Phone API 36 / configured JDK. The build reported one Kotlin warning at `ui/camera/ViewfinderOverlay.kt:52`.
- Install/run action: installation completed successfully on the Medium Phone API 36 target. The camera and photo interaction flows were not manually rechecked after the package move.
- No unit or instrumentation tests were run for T-07.

### Verification summary moved from design.md — 2026-10-31

Historical prototype testing includes OnePlus 13R. On 2026-10-27, the T-06 debug build and installation passed on the Medium Phone API 36 emulator using JDK 21. Selected scoring-UI, mode-switching, pause/resume, source-navigation, focus and capture checks are recorded below. Automated tests and lint have not been rerun for T-06; real scoring, enhanced-image comparison and complete course acceptance coverage are not claimed as verified. On 2026-10-31, T-09 to T-11 on-device scoring was built, unit-tested and exercised on the same emulator; it has not yet been run on a physical phone.
