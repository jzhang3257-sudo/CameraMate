# Design

**Owns:** how the UI, state, and storage work together to meet the acceptance criteria in [spec.md](./spec.md).
**Does not own:** required behavior (see [spec.md](./spec.md)); tasks and schedule (see [plan.md](./plan.md)).

**Due:** M2 · Update whenever the structure of the app changes.

[Back to INDEX](./INDEX.md)

---

## 1. Architecture Overview

The following diagram describes the planned course architecture. The current app uses native Android Views and CameraX, with Internet access for optional cloud AI Compose. Manual, Live and photo scoring run the team's FrameSense model on the phone with ONNX Runtime; no frame leaves the device for scoring. AI Compose asks before sending a preview to OpenRouter/Gemini; photo enhancement now uses a separately confirmed three-style request. The planned Compose architecture below is not a description of the current implementation.

```mermaid
flowchart LR
    UI[Compose screens] -->|user events| VM[Planned screen state holder]
    VM -->|UI state| UI
    VM --> CAM[Planned camera adapter]
    CAM --> HW[Android camera APIs]
    VM --> FLOW[Planned analysis coordinator]
    FLOW --> CONTRACT[Shared scoring result contract]
    CONTRACT --> VM
    FLOW --> MODEL[On-device FrameSense model - ONNX Runtime]
    VM --> PICKER[Android system photo picker]
    VM --> PHOTO[Photo repository]
    PHOTO --> MEDIA[Android MediaStore]
```

### Current implementation

The Android prototype uses Kotlin, native Android Views, CameraX and lifecycle-aware coroutines. It does not use the course starter's Jetpack Compose UI. Source files are grouped under `edu.wisc.cameramate` by presentation, camera, data, domain, and shared media/JSON responsibilities:

| Package | Responsibility | Main classes |
|----------|----------------|--------------|
| `ui` | Activity entry point and app-level UI coordination | `MainActivity` |
| `ui.camera` | Camera screen, camera controls, viewfinder overlay, and score wording | `CameraScreen`, `CameraControls`, `ViewfinderOverlay`, `ScoreText` |
| `ui.photo` | Photo preview presentation | `PhotoPreview` |
| `ui.viewmodel` | Retained camera/session, latest score, and fix/undo state; 360° capture and walk-through steps | `SessionViewModel`, `SphereCaptureViewModel` |
| `ui.panorama` | 360° capture screen, 360° album and set page, 360° viewer and walk-through viewer | `SphereCaptureActivity`, `SphereGuideOverlay`, `PanoramaLibraryActivity`, `SphereSetActivity`, `PanoramaViewerActivity`, `TourViewerActivity`, `SphereRenderer` |
| `camera` | CameraX binding, capture, focus, zoom, and exposure controls; 360° capture camera with automatic exposure per shot | `CameraSession`, `PanoramaCamera` |
| `data.local` | Photo import, local working files, export, and score history; 360° shot sets, the 360° album, the background stitching queue, exports, walk-throughs, stitching I/O, the JNI bridge to the OpenCV blend (C++ in `app/src/main/cpp`) and Photo Sphere metadata | `PhotoImport`, `PhotoStorage`, `AnalysisHistoryRepository`, `PanoramaStorage`, `PanoramaLibrary`, `StitchQueue`, `PanoramaExport`, `TourStorage`, `PanoramaStitching`, `NativeSphereBlend`, `PanoramaXmp` |
| `data.ml` | On-device model inference with ONNX Runtime and the choice of model | `ShotScorer`, `ShotScorers`, `CropRankerScorer`, `CropRankerSpec` |
| `data.remote` | Client for configured cloud composition requests | `DirectAiRequest`, `EnhancementClient` |
| `domain.model` | Scoring result, composition/adjustment plan and 360° shot contracts | `ShotScore`, `ComposePlan`, `EnhancementSet` (legacy `AdjustmentPlan` remains for old edits), `SphereShot` |
| `domain.logic` | Scoring rules, camera feedback, and composition geometry; 360° shot plan, feature alignment, stitching, seams, pole-cap fill, viewer and walk-through maths | `ShotScoring`, `CameraFeedback`, `CompositionGeometry`, `SpherePanorama`, `SphereFeatures`, `SphereStitcher`, `SphereSeams`, `SphereGapFill`, `SphereView`, `WalkThrough` |
| `image` | Bounded bitmap decoding and local image adjustments | `ImagePipeline` |
| `core.json` | Strict JSON parsing shared by plan validation | `StrictJson` |

This package move clarifies file ownership but does not yet make the layers independently replaceable: `MainActivity` still coordinates several UI, camera, and photo flows. The plan and adjustment models currently include their JSON parsing/serialization contract, and camera feedback consumes camera-result JSON.

`MainActivity` coordinates user actions, the lifecycle-bound Live timer, and one pending score job that is separate from other camera work, so scoring never blocks capture or camera controls. `SessionViewModel` retains working state and guidance choices. `CameraSession` binds the camera and applies supported controls. `MainActivity` obtains a `ShotScorer` from `ShotScorers`; `CropRankerScorer` runs the model off the main thread; `ShotScoring` turns model outputs and frame brightness into a `ShotScore` and is plain Kotlin covered by unit tests. The camera UI classes render the filled preview, translucent score card, source/mode controls and swipe actions.

AI Compose asks for confirmation before sending a preview to the configured service through `EnhancementClient`; its restored route still needs an end-to-end test. Photo enhancement confirms a photo-preview upload and renders three style plans locally; see [Photo enhancement](#photo-enhancement-t-15) below. Manual focus, zoom and exposure controls remain available. The app cannot physically move the phone or guarantee optical lens switching.

Photo import and saving use `data.local.PhotoImport` and `data.local.PhotoStorage`. Originals are preserved. Working files remain in app-private storage; a user can explicitly save a photo to Android media storage.

### Photo enhancement (T-15)

The canonical `code/app/src/main/resources/enhancement-rules.json` supplies style bounds and editing intentions to Android and Python. Both generate the response schema and prompt from these rules and strictly validate style uniqueness and ranges. AI Compose retains its separate protocol. SessionViewModel owns photo request state, one repair budget, source identity, cached result paths, selection, expansion, scroll and per-style save state. A confirmed upload sends a bounded JPEG; small local previews are checked against the original and each other using pixel differences and additional clipping. Only the selected style is rendered at the existing 2048-pixel output limit for gallery save. PhotoStorage publishes pending MediaStore entries and cleans failed work. The original remains immutable. UI comparison uses bounded previews and preserves its view hierarchy while expanding.

### AI Beautify (T-23)

Implements AC-18. **AI Beautify** is a sibling of **AI Enhance** on the photo page. The cloud model does not return an edited image; after an explicit upload confirmation it returns a strict **region plan** (`BeautifyAdvice`: full face polygon, smoothing polygons with per-region strength/feather/texture, protect polygons for eyes/brows/lips/hair/glasses, blemish boxes and global lip/eye/blush/shaping values). The phone rasterizes those polygons, combines them with its skin/face masks and applies a guided filter with high-frequency detail retention, a local whitening LUT and small makeup/shaping steps. The original and the actual render stay on the phone. An **On-device only** option keeps the previous GPUPixel/CPU behavior without uploading. The GPUPixel AAR (Apache-2.0, 2.5k★, about 5 MB) and CPU guided filter remain the fallback; the debug APK is about 78 MB.

| Piece | File | Job |
|---|---|---|
| Face detector | `data/ml/FaceDetector.kt`, `FaceDetectionSpec.kt`, `YuNet.kt` | YuNet runs on ONNX Runtime at a fixed 640 x 640 BGR input. `YuNet` decodes the three stride grids (cls/obj, box centre + log size, five landmarks), runs greedy NMS and maps boxes back to normalized image coordinates. The detector is a process singleton with a `Mutex`; a load failure is reported to the pipeline, which falls back to a skin/centre mask instead of disabling the button. |
| GPU skin engine | `image/GpupixelBeautifier.kt` | GPUPixel's `BeautyFaceFilter` receives the bitmap as RGBA through `GPUPixelSourceRawData` and returns RGBA through `GPUPixelSinkRawData`. Strength maps to `skin_smoothing` 0.65–0.87 and `whiteness` 0.43–0.63 over the three presets. It is initialized once from `MainActivity`; the AAR has no x86_64 libraries, so the pipeline checks `SUPPORTED_ABIS` and falls back to the CPU path on the emulator. |
| CPU details and fallback | `image/SkinMask.kt`, `GuidedFilter.kt`, `BeautifyCurves.kt`, `BeautifyQuality.kt` | After the GPU pass, the CPU adds a subtle lip/cheek tint, eye brightening and the five-landmark face-slim/eye-enlarge warp (`BeautifyPipeline.applyFaceDetails`). On x86_64/init failure the older full CPU path remains: skin probability is a soft YCbCr/HSV union gated by saturation, face/eye/mouth masks are feathered ellipses, a half-resolution guided filter preserves texture, and a 256-entry LUT lifts shadows, compresses highlights and adds warmth. The same quality gate checks skin difference, clipping and variance; the GPU path skips the background-difference term because GPUPixel is already skin-aware, while the CPU fallback keeps it. It falls back to a lower preset rather than failing. |
| Pipeline | `image/BeautifyPipeline.kt`, `data/local/PhotoStorage.kt` | `BeautifyPipeline.prepare` decodes at 720 px, detects faces (the pass keeps up to three), runs GPUPixel plus the CPU detail/warp pass, and writes `edits/<uuid>/beautify/{original,beautified}.jpg` plus `beautify.json` only after the whole pass succeeds. `renderFull` re-renders the current strength at 2048 px and renames a pending file into place. `PhotoStorage.save` adds the `beautified` variant, so MediaStore gets `CameraMate_<epoch>_beautified.jpg` without touching `_original` or `_enhanced`. |
| Contracts | `domain/model/BeautifyAdvice.kt`, `BeautifyPlan.kt` | Advice validates `version`, 1–8 smoothing polygons (3–32 points), 0–8 protect polygons, 0–16 blemish boxes and six global values; coordinates are normalized, strengths/feather/texture are bounded, duplicate/extra fields are rejected and the raw answer is capped at 32 KB. `beautify.json` records `strength/faceCount/faces/detector/algorithm/originalPreserved`; `advice.json` stores the region plan. Neither stores raw pixels or a photo hash. |
| State | `ui/viewmodel/SessionViewModel.kt` | `BeautifyStatus` (Idle, Loading, Ready, Error, Cancelled, SaveError), one `beautifyJob`, a generation token and a photo-identity check; `SavedStateHandle` retains started/path/strength/expanded/saved/face count. Beauty and enhancement previews are mutually exclusive; changing photo or clearing one cancels and clears the other. |
| UI | `ui/MainActivity.kt`, `ui/camera/CameraScreen.kt`, `ui/photo/BeautifyComparison.kt` | The photo page shows equal-width **AI Enhance** / **AI Beautify** buttons. The result page uses a custom split view: left original, right beautified, drag divider, and an accessible Show original / Show result toggle. Natural (0.55), Balanced (0.75) and Strong (0.95) re-render after a 250 ms debounce. Back, Retake, Take another and `onStop` cancel or clear the pass; a late result is discarded. |

**Why a region plan instead of a cloud render.** Returning a generated image changes identity, costs $0.03–0.06 per image and adds a second privacy surface. A JSON plan costs only vision tokens, keeps the render deterministic and local, and lets the phone decide exactly where smoothing/whitening applies. GPUPixel's global filter was useful for a strong whitening base but destroyed texture; the AI plan plus guided filter solves the targeting and detail-preservation problems that made the first two attempts look worse than a phone's built-in beauty mode. A region plan cannot recover a pixel-accurate segmentation mask; the local skin probability and feathering refine the AI polygons.

**Known limits.** The cloud planner's polygons are approximate; local skin probability and feathering refine them, but a bad plan can miss part of a cheek or smooth a hat. The cloud call uploads one preview; provider retention/terms and explicit consent are part of the feature, not an afterthought. The local renderer is still a guided filter, not an OEM face parser, so very deep skin, heavy blemishes, glasses glare and multiple faces need calibration. A 2048 save re-runs only the local render because `advice.json` is reused; the live emulator save took 2.5 s and the CPH2647 save 6.7 s for 1268 × 2048. The plan/advice validation and region rasterizer are covered by JVM tests; a real-phone portrait comparison is still needed.

### 360° capture, stitching and viewing (T-18 to T-20)

Implements AC-15, AC-16 and AC-17 in [spec.md](./spec.md#3-acceptance-criteria). Why the set is stitched on the phone is recorded under [Design Decisions](#6-design-decisions); test results are in [TESTING.md](./docs/TESTING.md).

**Capture (AC-15, T-18).**

| Piece | File | Job |
|---|---|---|
| Shot plan and pose maths | `domain/logic/SpherePanorama.kt` | `SpherePlanner` puts rings at 0° and ±45° (0°, ±30°, ±60° for a vertical FOV under 60°). Until T-25 it added one shot straight up and one straight down; the one down always showed the photographer's legs and feet, so the caps around the poles are now filled after stitching instead (pipeline step 9). Each ring's count keeps 30 % overlap at the frame centre, and odd rings are offset half a step. `LensGeometry` derives the 4:3 portrait FOV from sensor size, focal length and zoom (fallback 50° × 64°). `PhoneOrientation` turns the rotation matrix into camera axis, yaw, pitch, roll and screen projection. `CaptureGate` triggers a shot within 3.5° of the next target, at under 12° roll (ignored at the poles) and under 8°/s, after a 250 ms dwell. |
| Camera | `camera/PanoramaCamera.kt` | Binds Preview and ImageCapture at 4:3 with no viewfinder crop, chooses the minimum zoom ratio (ultra-wide where the phone exposes it), and leaves exposure and white balance automatic for every shot, as the main camera does (T-21; T-18 locked them at Start). `takePhoto` reports when the camera starts the exposure (`onCaptureStarted`). `releaseControls()` in `onPause` returns to 1x before the main screen can bind again. |
| Screen | `ui/panorama/SphereCaptureActivity.kt`, `SphereGuideOverlay.kt` | Portrait-only Activity. The `TYPE_GAME_ROTATION_VECTOR` sensor (falling back to `TYPE_ROTATION_VECTOR`) drives the dots. The preview uses FIT_CENTER, so the overlay knows exactly where the captured frame is on screen. Since T-22 a shot's pose is read, and the phone vibrates, when the exposure starts rather than when the shot is triggered, so the user does not turn away before the photo is taken and the pose is the one the photo was taken at; without that callback the pose at the trigger is kept. Since T-25 leaving keeps the shots (the leave dialog is gone) and a set without any shot is removed. A set is continued later after lining up with a faded earlier shot of it shown over the preview (`AlignTarget`; the start view cut from `panorama.jpg` when the shots were deleted), and shots taken after that are turned back into the set's frame with `PhoneOrientation.rotateYaw`. Every time the sensor is unregistered its heading may restart elsewhere, so headings carry a sensor epoch and are never compared across epochs; the screen asks to line up again instead. |
| State | `ui/viewmodel/SphereCaptureViewModel.kt` | Session folder, plan, start yaw, captured shots and the capturing flag, plus since T-25 the step (`SphereStep`: ready, capturing, finished, align, aim, walk, look back, calibrated), the heading offsets of a continued set and of the walk-through with the epoch each holds in, the last finished set, and the walk-through draft and look back. Survives configuration changes; shots, manifests and walk-throughs are on disk, so nothing that matters lives only here. |
| Storage | `data/local/PanoramaStorage.kt` | `files/panoramas/<yyyyMMdd-HHmmss>/shot_NN.jpg` plus `capture.json` (version 1). The manifest holds FOV, zoom, lock status (always false since T-21), start yaw, targets, and each shot's yaw/pitch/roll and rotation matrix, plus since T-22 `shutterDelayMillis` (trigger to start of exposure) and `turnBeforeShutterDeg` (how far the phone turned meanwhile) when the camera reports the start; it is rewritten after every shot or undo. Since T-25 `readSession` reads it back to continue a set; ZIP export moved to `PanoramaExport` (see Stitching). |

**Camera handoff.** `CameraSession.close()` now unbinds only its own use cases instead of `unbindAll()`. The main screen's `onStop` runs after the capture screen has already bound the camera, so `unbindAll()` would have torn down the new binding. The main screen still unbinds everything before it binds again.

**Stitching (AC-16, T-18, T-19 and T-21).**

| Piece | File | Job |
|---|---|---|
| Stitcher | `domain/logic/SphereStitcher.kt` | Pure Kotlin, unit-tested with no Android dependency (see the pipeline below). Aligns poses and the focal length; its own seams and blend are the fallback when the native library is missing. |
| Features (T-22) | `domain/logic/SphereFeatures.kt`, `data/local/NativeShotFeatures.kt`, `cpp/sphere_features.cpp` | `ShotFeatures` is the interface the stitcher uses; on the phone OpenCV finds SIFT features in each decoded shot (3000 at most, after evening out contrast with CLAHE 2.0 on 8 × 8 tiles, contrast threshold 0.02) and matches two shots among the features the stitcher marks as lying in their overlap (ratio test 0.8, kept only when matching the other way round agrees). `RotationFit` fits rotations to matched directions (Horn's quaternion method) and robustly (random pairs of matches, 1.5° tolerance). |
| Native blend | `data/local/NativeSphereBlend.kt`, `cpp/sphere_blend.cpp` | JNI bridge to `libcameramate_stitch.so`, which uses OpenCV 4.14's stitching module (step 8 below). Built with CMake through the NDK and linked statically against the OpenCV Android SDK, which the Gradle task `prepareOpenCvSdk` downloads once, checks against its SHA-256 and unpacks under `code/.opencv/` (not committed). The Maven `org.opencv:opencv` AAR is not used: its library leaves the stitching module out. |
| Loading and output | `data/local/PanoramaStitching.kt` | Reads `capture.json`. Decodes each shot with its EXIF orientation applied, at about the output's detail and under 14 M pixels in total. Blends with OpenCV into one bitmap (or, without the native library, renders 64-row strips on all cores) and writes `panorama.jpg` (JPEG quality 90), plus `stitch.json` with the blender used, focal scale, matched pairs, per-shot corrections and rotations, gains and time, and since T-22 how every neighbouring pair was lined up (`features`, `rejected`, `pattern` or `none`) with the median and 75th percentile of the angle left between its matched features. **Save to Photos** copies the file through MediaStore unchanged, so the XMP is kept. |
| Photo Sphere metadata | `data/local/PanoramaXmp.kt` | Adds a GPano XMP APP1 segment (`ProjectionType=equirectangular`, full and cropped size 4096 × 2048) after the JFIF header. |
| Background queue (T-25) | `data/local/StitchQueue.kt` | Finish enqueues one WorkManager `CoroutineWorker` per set (unique work `stitch-<id>`, kept if already queued), run as a foreground service (data sync; media processing on Android 15 and later) with a low-importance progress notification and a result notification that opens the album. A process-wide mutex stitches one set at a time, so two sets never hold their bitmaps together. Progress reaches the album and the capture screen through WorkInfo at most every 300 ms. A set whose `panorama.jpg` exists is skipped; a failure writes `stitch.failed` with the reason (memory, incomplete, other). Leaving the 360° screen cancels nothing; only **Stop making the photo** and **Delete** cancel a set's work. |
| Album and set page (T-25) | `data/local/PanoramaLibrary.kt`, `ui/panorama/PanoramaLibraryActivity.kt`, `SphereSetActivity.kt`, `PanoramaUi.kt` | A set's state is read from its folder alone: interrupted (manifest not complete), ready, failed (`stitch.failed`), done (`panorama.jpg`) and saved (`saved.txt`); the queue's waiting or stitching state is laid over it. The album lists walk-throughs and sets, newest first, and holds **Open 360° photo**. A set's page offers what fits its state: continue, make photo, try again, view in 360°, export, delete the shots (keeps the photo) and delete (also takes the set out of its walk-through). Neither screen is exported. |
| Export (T-25) | `data/local/PanoramaExport.kt` | Save to Photos, share the photo and share the shots can be chosen together and go out through one share sheet; one failing does not stop the others. ZIPs (the shots with `capture.json` and `stitch.json`, or a walk-through with `tour.json` and each spot's photo) are written uncompressed to `cache/exports/` through the FileProvider `exports/` path, reused while newer than their sources, removed after six hours (on every export and when the album opens) and refused when free space is short; the old `<id>.zip` left next to the shots is deleted. |
| Capture screen after Finish (T-25) | `SphereCaptureActivity` | The set is queued at once and a page offers **View this set**, **Add a next spot**, **Shoot another set** and **Leave**; the camera and rotation sensor stay on for the next spot. |

**Pipeline.** Every step can be cancelled.

1. **Camera model.** Pinhole camera with the recorded FOV. Each shot's rotation is its `rotationMatrix` turned by `-startYawDeg`, so longitude 0 is the start direction and longitude grows clockwise.
2. **Wide focal search.** Focal scales from 0.5× to 2× are tried with the sensor poses, allowing a shift of up to 8°. This catches cameras whose reported FOV is far off. The emulator's virtual-scene camera reports 88° × 104°, but its pictures span about 52° × 66°.
3. **Pose correction.** The recorded directions are several degrees off (2–6° between neighbouring shots on the 2026-11-18 and 2026-11-19 phone sets), so shots are lined up from their content.
   - **Feature pairs (T-22).** For each pair of overlapping shots, the features of one that the current poses put inside the other (with a margin of about 10° beyond the frame for sensor error) are matched. The rotation that brings most matches within 1.5° of each other is found robustly; the pair counts when at least 12 matches and 30 % of them agree with it.
   - **Pattern pairs.** A pair without enough features (a plain wall) is matched as before: both shots are rendered onto a shared tangent plane centred between their axes, as grey patches, and a coarse-to-fine search for shift and in-plane rotation maximises normalised cross-correlation, with a parabola for sub-pixel precision. A match is kept only with NCC ≥ 0.5, enough overlap and enough texture; a shift (tx, ty) and turn φ become the rotation Δ = −ty·e1 + tx·e2 + φ·m. Overlaps with neither link their two shots weakly, so a shot with no usable overlap follows its neighbours.
   - **Bundle adjustment (T-22).** All shots' rotation corrections are solved together over every agreeing feature match (the two world directions of a match must coincide), plus the pattern pairs and links, counted like 10 matches each, and a weak pull towards the sensor pose. Ten Gauss–Newton rounds relinearise; each match is weighted by a soft-L1 loss whose scale narrows from 8° to 0.5°, so shots far off at first are brought in and stray matches (a moving leg, a repeated floor pattern, a near object) lose their pull. A feature pair whose matches still disagree by more than 2° (median) afterwards was matched wrongly: it is reported as `rejected`, dropped, and the rest solved again (up to three times). Without the native library, only pattern pairs are used, as before T-22.
   - The pass runs twice.
4. **Fine focal search.** Between the two pose passes, the focal scale is refined in 2 % steps, with a parabola, on the matched pairs only.
5. **Gains.** Per-shot RGB gains come from the mean colour of matched overlaps (least squares with a prior of 1, limited to 0.6–1.6).
6. **Seams and blend (T-19).** The output is equirectangular, 4096 × 2048, built from a grid of 16-pixel cells (`domain/logic/SphereSeams.kt`).
   - Each cell keeps up to six covering shots, with their colour and their feather weight.
   - `SeamLabeler` gives each cell one shot by α-expansion graph cuts (Dinic maximum flow). The data term prefers the shot whose centre is nearest, and the seam term is how much two neighbouring shots disagree at both cells. Seams therefore run along floor, wall or sky where shots agree, and an object that looks different in two shots (nearby furniture seen with parallax) stays whole in one of them.
   - Detail comes from the labelled shots of the four nearest cell centres, bilinearly weighted, so a seam fades over one cell instead of stepping.
   - The low band is a window-weighted mix (± 3 cells) of the labelled shots, then blurred (two box blurs of ± 2 cells), so brightness changes over about ± 100 pixels around a seam.
   - Uncovered pixels are neutral grey; the caps around the poles are then filled (step 9).
   - The first version (T-18) blended detail from the best-weighted shot with only an 8-pixel transition; a phone test showed hard brightness steps and furniture cut in half.
7. **Pose links (T-19).** Overlaps that cannot be matched still link their two shots weakly (weight 0.05 against about 0.2–0.8 for a match), so a shot with only plain overlaps follows its neighbours' drift correction.
8. **OpenCV blend (T-21).** Steps 5 and 6 are replaced on the phone by OpenCV's stitching module, fed with the poses and focal length from steps 1–4 (no feature matching).
   - Each shot is projected into an equirectangular canvas with the same camera model. Outside its frame the picture is mirrored rather than left black (only the mask marks the frame), as OpenCV's own pipeline does; black there showed as dark rims and halos after blending. Seams and exposure are worked out at a quarter of the output width (1024 × 512), then the result is composed at 4096 × 2048.
   - **Exposure and white balance:** `ChannelsCompensator` gives each shot one gain per colour channel from the mean colour of every geometric overlap, with three feeds. Plain ceilings and sky are included, because no match is needed. Gains per 64-pixel block (`BlocksChannelsCompensator`) were tried and left a synthetic plain ceiling less even (14 % against 3.2 % spread).
   - **Seams:** `GraphCutSeamFinder` with the colour-and-gradient cost runs on the compensated images, so a leftover exposure difference does not steer the seam.
   - **Blend:** `MultiBandBlender` with 7 bands, so low frequencies change over a wide band while detail stays sharp. This removed the hard line between the straight-up shot and the 45° ring in sets that still have one.
   - **Auto exposure:** when the finished sphere's area-weighted median is dark, it is lifted towards mid-grey in linear light (at most 8×, only when worth more than 15 %), with a soft shoulder so bright windows roll off instead of clipping. A normally exposed set is left unchanged (gain 1, recorded as `exposureGain` in `stitch.json`). It rescues sets shot with the old lock; it cannot fix their colour cast.
   - **360° wrap:** the canvas is wider than 360°. Shots near −180° are placed a second time one turn later, so one stretch of the canvas holds the whole sphere without a break, and 20° where both copies are complete are cross-faded when the canvas is folded back.
   - Native work runs on the CPU (OpenCL is off), and the progress callback lets Cancel stop it between shots.
9. **Pole caps (T-25).** `domain/logic/SphereGapFill.kt` fills the caps around straight up and straight down that no shot covers, after either blender and before the JPEG is written. From the first row every pixel of which some shot covers, each row towards the pole continues the row before it, blurred over about 3° of arc (wider towards the pole, the whole row at it), so the cap fades into one even colour. The last 8 % of a frame inside a cap fades into the fill, so no frame edge shows. With the main lens each cap reaches about 13° from its pole; an ultra-wide lens leaves none. Sets shot before T-25 keep their straight-up and straight-down shots and need no fill.

**Viewer (AC-17, T-20).**

| Piece | File | Job |
|---|---|---|
| Sphere and view maths | `domain/logic/SphereView.kt` | `SphereMesh` builds a 48 × 96 unit sphere with texture coordinates in the stitcher's layout: u = (lon + 180°) / 360°, v = (90° − lat) / 180°, start direction at u = 0.5. The seam column is duplicated, so the texture never wraps. `SphereViewState` holds yaw, pitch (limited to ±89°) and field of view (30°–100°, default 80°), and produces column-major view and projection matrices. Dragging moves the picture with the finger. Motion mode uses the rotation-sensor matrix as a window into the room, with a yaw offset chosen when it starts so the view does not jump; dragging then turns only that offset. Pure Kotlin, unit-tested. |
| Renderer | `ui/panorama/SphereRenderer.kt` | OpenGL ES 2.0, one textured draw call per frame, rendered only when something changes. The photo is uploaded within `GL_MAX_TEXTURE_SIZE` (halved if needed; the sides are powers of two, so mipmaps are kept) and uploaded again after a lost context. |
| Screen | `ui/panorama/PanoramaViewerActivity.kt` | Portrait, full screen. Drag, pinch and double-tap gestures, plus a **Move phone** / **Use touch** button, which is hidden without a rotation sensor. The rotation sensor runs only in motion mode while the screen is resumed. The activity opens only files inside `files/panoramas/` (canonical-path check) and is not exported. It is reached from **View in 360°** on a set's page, or from **Open 360° photo** in the 360° album. That button uses the system photo picker, and `PanoramaStorage.openForViewing` copies the chosen photo into `panoramas/opened/`, replacing the previous copy, after checking that it is 2:1 (`isEquirectangularSize`, within 1 %; at most 64 MB). |

**Walk-through (AC-19, T-25).** Several 360° spots joined so the user can step from one to the next, as a first step towards a walk-in tour without depth or 3D reconstruction.

| Piece | File | Job |
|---|---|---|
| Model and geometry | `domain/logic/WalkThrough.kt` | `TourSpot` (panorama folder, the sensor yaw at that spot's Start, floor position in metres) and `Tour`. `WalkThrough` turns the angle down to a floor spot into a distance (camera 1.4 m above the floor; 0.5–6 m accepted), steps along a sensor yaw, and gives each spot's floor markers (yaw and pitch in that spot's photo, nearest first, within 10 m) and the heading to keep when stepping. `lookBack` (T-25) turns the look back from a new spot at the previous spot's floor into a heading correction and the mean of the two distances; a correction over 30° within one sensor epoch is refused as a bad aim. Pure, unit-tested. |
| Storage | `data/local/TourStorage.kt` | `files/tours/<id>/tour.json` (version 1): spots in order, each pointing at a folder under `files/panoramas/`; folder names are checked so a spot cannot point outside it. Saved at Set spot and after every spot, with a `finished` flag since T-25. Deleting a set takes it out of every walk-through, and one left without a spot is deleted. |
| Capture | `SphereCaptureActivity`, `SphereCaptureViewModel` | After Finish, **Add a next spot** starts a draft walk-through holding the set just finished; it is saved only at **Set spot**, and backing out or **No next spot, just the 360° photo** drops it while the set's photo is still made. The user aims the centre ring at the floor where they will stand; the hint shows the estimated distance, and **Set spot** records the direction and distance. At the new spot they aim back at the previous spot's floor and tap **Aimed back**; Start then applies the correction and the spot is added at Finish, without waiting for any photo. Every step goes back one step. **End walk-through** marks it finished; **Add more spots** in the album continues it after lining up with the last spot. |
| Viewer | `ui/panorama/TourViewerActivity.kt`, `SphereRenderer` | The current spot in the sphere view (drag, pinch, double tap), with an oval on the floor towards each other spot and its number and distance. Tapping one turns to it (35 % of 1.3 s), then zooms the old photo in to 40° while the next fades in from 100° to 80°, facing the same way in the room. `SphereRenderer` draws the second photo with alpha and makes it the photo without uploading it again. Only spots whose photo is made are shown, starting at the first; the album opens it once two are. Not exported; photos are read only inside `files/panoramas/`. |

**Known limits.**

- Walk-through directions depend on the game rotation vector keeping its heading. When the sensor is restarted (leaving the screen, switching apps) the screen asks to line up with an earlier shot again, and the look back at each new spot corrects what drifted while walking; whether the heading really restarts on the team's phones is not yet measured. Distances come from the aim angle and an assumed camera height, so markers can be off by some degrees or tens of centimetres.
- Target placement on screen depends on the reported FOV; auto-capture uses angles only, so it is unaffected. A slightly wrong FOV changes only the overlap.
- Large-screen devices may ignore the portrait lock on Android 16; the capture overlay and the viewer's motion mode assume portrait.
- **Parallax:** turning around the body instead of the lens leaves ghosting near close objects.
- **Plain overlaps:** where neither features nor the overlap pattern can be matched (a white ceiling above a window, say), a shot keeps its recorded direction, which can be a few degrees off, so a straight edge crossing such a seam can still step. Reading the pose when the exposure starts (T-22) is meant to make those directions closer; not yet measured on a phone.
- **Gaps:** a set planned from a wrong FOV can leave gaps that stitching cannot fill; the emulator does this, see TESTING.md.
- **Memory:** stitching needs roughly 60 MB of Java heap for the shots plus a 32 MB bitmap, and the OpenCV blend about 150–250 MB of native memory for its canvas. Since T-25 this can run while the next set is shot; memory and heat on the team's phones are not yet measured.
- Every set on the phone, stitched or not, is in the 360° album (T-25). 360° photos from elsewhere, such as other 360° cameras, open through the photo picker in the album.

## 2. UI

| Screen | Purpose | Acceptance Criteria Supported |
|--------|---------|-------------------------------|
| S01 Welcome and guidance setup | Explain guidance and image handling before analysis; enable guidance or continue camera-only | AC-01 |
| S02 Manual camera | Show preview, Manual/Live controls, score, capture, photo selection, and settings | AC-03, AC-04, AC-06 |
| S03 Manual scoring | Keep preview available while one view is scored; allow cancellation or capture | AC-04, AC-12 |
| S04 Score and guidance | Show overall and dimension scores, one Start here action, physical advice, supported camera changes, and rescore | AC-05, AC-06, AC-07 |
| S05 Live guidance | Show periodic results; pause/resume; return to Manual; stop analysis when leaving the camera | AC-08, AC-13 |
| S06 Captured photo preview | Save the original, score the photo, or retake | AC-09, AC-10 |
| S07 Selected photo | Use the system photo picker and expose only the selected image | AC-10 |
| S08 Photo scoring | Score a captured or selected photo; allow cancel back to its source | AC-10, AC-12 |
| S09 Photo feedback | Explain the score and give advice for a future shot without editing the image | AC-11 |
| S10 Settings and help | Toggle guidance, reset camera settings, explain modes, and return to the prior camera state | AC-13 |
| S11 Camera permission unavailable | Offer device settings, photo selection, or retry | AC-02 |
| S12 Guidance unavailable | Clear the failed score; offer retry, return to the source, or continue without guidance | AC-12 |
| S13 360° capture | Plan and auto-capture the shot set; Undo and Finish; after Finish view the set, add a next spot, shoot another set or leave; line up to continue a set; the walk-through steps | AC-15, AC-19 |
| S14 360° album and set page | Sets and walk-throughs with their state and background stitch progress; per set View in 360°, Export, Continue, Try again and Delete; Open 360° photo | AC-16, AC-17, AC-19 |
| S15 360° viewer | Look around a stitched or chosen 360° photo by touch or by moving the phone | AC-17 |
| S16 Walk-through viewer | Step from spot to spot by tapping markers on the floor | AC-19 |

The table above describes the approved wireframe target, not a claim that all screens are implemented. The current app provides camera preview, capture, photo selection, and on-device scoring (T-11). Manual scores one view when requested; Live rescores about every three seconds and can pause/resume; a captured or selected photo can be scored for future-shot advice. Three-style enhancement is implemented under T-15; setup (S01), settings/help and other planned flows still have gaps. S13–S16 are implemented as separate screens; see [360° capture, stitching and viewing](#360-capture-stitching-and-viewing-t-18-to-t-20).

In the current UI, Manual/Live controls appear above the camera preview before capture. Original/Enhanced/Live camera controls select the photo or camera source after a photo exists; they do not select the scoring mode. Camera and photo action buttons share a swipe pager that displays one full button at a time and preserves the selected page during score refreshes. Status occupies one line; tapping Info opens the full message. The preview uses FILL_CENTER, camera controls use a translucent gradient, capture uses the viewfinder aspect ratio, and tap focus maps through PreviewView for the filled frame.

The translucent score card (S04 and S09 combined) shows the overall score and band, the three dimension scores, and the single Start here line ("Next time" for a photo). To keep the screen simple for beginners, the one-tap camera fix is a button inside the card rather than another swipe action: **Fix it · 1.8x zoom · +0.7 EV** applies the supported values, then the same button becomes **Undo fix** and restores the previous values. Manual zoom/EV changes, Reset, camera switching and AI Compose clear the Undo state. Details expands the You move list, the Camera can adjust list, any control this camera cannot change, and the on-device disclosure. When the model finds a better nearby view, the viewfinder overlay draws a dashed **Better frame** rectangle; it is hidden as soon as zoom or EV differ from the values the frame was scored with.

**Navigation:**

```mermaid
flowchart LR
    S01[Setup] --> S02[Camera - Manual]
    S02 --> S03[Score one view]
    S03 -->|success| S04[Score and guidance]
    S03 -->|cancel| S02
    S04 -->|rescore| S03
    S02 <-->|mode switch| S05[Camera - Live]
    S04 <-->|mode switch| S05
    S02 --> S06[Captured photo]
    S03 --> S06
    S04 --> S06
    S05 --> S06
    S02 --> S07[Selected photo]
    S11[Permission recovery] --> S02
    S11 --> S07
    S01 --> S11
    S02 --> S11
    S06 --> S08[Score photo]
    S07 --> S08
    S08 -->|success| S09[Photo feedback]
    S08 -->|cancel| S06
    S08 -->|cancel| S07
    S03 -->|failure| S12[Analysis failure]
    S08 -->|failure| S12
    S02 --> S10[Settings]
    S04 --> S10
    S05 --> S10
    S09 --> S02
    S02 --> S13[360° capture]
    S13 <--> S14[360° album]
    S14 --> S15[360° viewer]
    S14 --> S16[Walk-through viewer]
    S13 --> S02
```

In the planned workflow, settings returns to the camera state and mode from which it was opened. Capture cancels an in-flight manual score. Pausing Live or leaving the camera stops analysis. Permission and analysis failures preserve a path back to the camera or source photo.

**Wireframes:** Local copy of the submitted wireframe and milestone PDF: [CameraMate_Wireframes_Milestones_Submission.pdf](./docs/wireframes/CameraMate_Wireframes_Milestones_Submission.pdf). This local reference is Git-ignored per team request and will not be available in a fresh clone.

### App Icon

**Due: M2.** Design an original **adaptive icon**, the launcher icon format Android uses on Android 8.0 and later. It has three layers:

- **Foreground:** your artwork on a 108 × 108 dp canvas. Keep essential content inside the central 66 × 66 dp safe zone, because launchers crop the outer edges into different shapes (circle, rounded square, and so on).
- **Background:** a solid color or simple image, also 108 × 108 dp.
- **Monochrome:** a single-color version of the foreground, used when the user turns on themed icons (Android 13 and later).

Generate the density-specific versions (`mdpi` through `xxxhdpi`) from your layers with a tool rather than resizing them by hand: for example, Android Studio's **Image Asset Studio** (right-click `res` → **New** → **Image Asset**), or the `flutter_launcher_icons` package for Flutter projects. Before submitting, check the icon on an emulator with several launcher shapes and with themed icons on.

Also export a **512 × 512 px, 32-bit PNG** of the icon as `docs/assets/icon/icon.png`, following the requirements in [that folder's README](./docs/assets/icon/README.md).

| Item | Detail |
|------|--------|
| Concept | CameraMate photography guidance app; the repository contains the team logo assets |
| Colors | Logo SVG uses a dark navy-to-purple gradient with a white background; launcher background is white |
| Source files | `docs/assets/icon/cameramate-logo.svg` and `docs/assets/icon/icon.png` |
| 512 × 512 PNG | Present at `docs/assets/icon/icon.png` |
| Generated resources | Launcher XML in `code/app/src/main/res/mipmap-anydpi/`, foreground/background drawables, and density-specific mipmap assets |

## 3. State

| State Holder (e.g., ViewModel) | UI State It Exposes | Events It Handles |
|--------------------------------|---------------------|-------------------|
| `MainActivity` and `SessionViewModel` (current implementation) | Preview readiness, active operation, pending score, camera controls, source photo, prior edit, latest `ShotScore` and the camera settings it was scored with, settings before an active fix, Manual/Live selection and pause state | Capture (cancels a pending score), cancel, reset, import/export, score view/photo, switch guidance mode, pause/resume, Fix it / Undo, and return to camera |
| Planned analysis state holder (T-14) | Idle, loading, result and recoverable error as one observable state; today this state is spread across `MainActivity` and `SessionViewModel` | Coordinate score requests, cancellation, capture, mode changes, pause/resume and applying supported suggestions |
| `SessionViewModel` beauty state (T-23) | `BeautifyStatus` (Idle, Loading, Ready, Error, Cancelled, SaveError), current `beautifyPath`, strength, face count and saved flag | Start/cancel beautify, switch strength, save beautified, clear on photo change, restore from SavedStateHandle |
| `SphereCaptureViewModel` (T-18, T-19, T-25) | Session folder, shot plan, start heading, captured shots, capturing flag, the step (`SphereStep`), heading offsets with their sensor epoch, the last finished set, and the walk-through draft and look back | Start, shot taken, Undo, Finish (queues the set), Lined up, Set spot, Aimed back, End walk-through, back one step, leave (keeps the shots) |
| `StitchQueue` (T-25, WorkManager) | Each set's queue state, waiting or stitching with progress, as a flow over the work tagged for it | Enqueue (Finish, Make 360° photo, Try again), cancel (Stop making the photo, Delete) |
| `SphereViewState` (T-20, held by `PanoramaViewerActivity`) | Heading, pitch, zoom and whether motion mode is on | Drag, pinch, double tap, Move phone / Use touch, rotation-sensor updates |

## 4. Storage and Data

**Data model:**

| Entity | Key Fields | Source | Stored In |
|--------|------------|--------|-----------|
| Scoring result (`ShotScore`) | Overall score, Lighting/Composition/Framing scores, Start here dimension, lighting issue, You move hints, supported zoom/EV targets, unsupported controls, better-frame box, photo flag, model version | On-device FrameSense scoring | Room `analysis_history` stores the scores, Start here label and advice text, result kind `ON_DEVICE_FRAMESENSE`, and a private photo path when available; image bytes remain files |
| Image source | Camera frame or selected photo URI; captured original and save state | Camera preview, Android system photo picker, or capture action | Active workflow uses app-private files; a user may explicitly save a photo to MediaStore |
| Camera settings (planned) | Supported zoom and exposure values and device-confirmed result | Current Android camera | In-memory camera state; no preference persistence is implemented |
| 360° shot set | `shot_NN.jpg` (4:3, EXIF orientation) and `capture.json` version 1: field of view, zoom, lock status, start heading, targets, and each shot's yaw/pitch/roll and rotation matrix | 360° capture screen | App-private `files/panoramas/<yyyyMMdd-HHmmss>/`; the manifest is rewritten after every shot or Undo; `stitch.failed` and `saved.txt` mark a failed stitch and a copy in Photos (T-25); ZIP exports go to `cache/exports/` (FileProvider `exports/` path) and are removed after six hours |
| Stitched 360° photo | `panorama.jpg`, a 4096 × 2048 equirectangular JPEG (quality 90) with GPano XMP; `stitch.json` with focal scale, matched pairs, per-shot corrections, gains and time | On-phone stitching | The set's folder; **Save to Photos** copies it unchanged to MediaStore as `Pictures/CameraMate/CameraMate_360_<id>.jpg` |
| Walk-through (T-25) | `tour.json` version 1: spots in order (set folder, start heading, floor position) and a finished flag | 360° capture screen | App-private `files/tours/<id>/`; shared as one ZIP from `cache/exports/` |
| Opened 360° photo | One copy of a picked 2:1 photo (at most 64 MB) | System photo picker | App-private `files/panoramas/opened/`, replaced on each open |
| Beautified photo (T-23) | `edits/<uuid>/beautify/original.jpg` and `beautified.jpg` (720 px previews), `beautify.json` (normalized face boxes, strength, detector, algorithm), and `beautified-full.jpg` (2048 px) on save | GPUPixel skin + YuNet detail pass; no upload | App-private shot folder; an explicit save copies the full JPEG to MediaStore as `CameraMate_<epoch>_beautified.jpg`; original and enhanced files are untouched |

**How a frame is scored (T-10/T-11).** All constants are provisional and live in `ShotScoring`; they need calibration against real photos (see Open Questions in [spec.md](./spec.md#5-open-questions)).

1. The frame is the PreviewView bitmap (what the user sees) or the selected photo decoded to a 1024 px long edge, then downscaled to a 448 px long edge.
2. **Composition:** FrameSense (MobileNetV3-Small, GAICv2-trained) scores the current full frame and 36 same-aspect candidate views (scales 0.55/0.68/0.80/0.90 × 3×3 positions). Each view is resized to 224×224 with ImageNet normalization, matching training. The full-frame output (GAIC 1-5 scale, observed 1.6-3.5) maps linearly from 1.5-4.0 to 0-10.
3. **Framing:** gain = best candidate − full frame. A gain below 0.15 keeps the current frame (framing ≥ 8.8, "hold this framing"). Otherwise framing = 10 − 8 × gain (minimum 2). The best view's centre gives aim/tilt hints (±0.04 dead zone), and its size gives the zoom target (current zoom ÷ view width, rounded to 0.1 and clamped to the device range). If zoom is unsupported or out of range, the user is told to move closer and the control is named.
4. **Lighting:** from the luminance histogram, penalties for exposure error (needed EV = 2.2 × log2(0.46 ÷ mean luma)), clipped highlights, crushed shadows and low contrast. The EV target is quantized to the device step and range. It is never raised when highlights are already clipped.
5. **Overall** = mean of the three; the lowest dimension (ties: Lighting, Composition, Framing) is Start here. Bands follow AC-05.

**Example result (T-10).** The values below are what `ShotScoring.assemble` returns with the shipped baseline calibration for this input. The camera view is at 1.0x, 0 EV; the phone supports 1.0-8.0x zoom and -2 to +2 EV in 1/3 EV steps; the frame is well exposed (lighting 9.0, no EV change). The model scores the full frame 3.0, and the upper-right candidate view (55 % size) 3.6. The unit test `ShotScoringTest.documentedExampleResult` checks this exact output, so update both together.

| `ShotScore` field | Meaning | Example |
|---|---|---|
| `overall` | Mean of the three dimensions, 0-10, one decimal | `6.7` (band: Needs improvement) |
| `lighting` | Luminance rules, 0-10 | `9.0` |
| `composition` | Model score of the current full frame, mapped to 0-10 | `6.0` |
| `framing` | 10 − penalty × gain of the best nearby view (floor 2) | `5.2` |
| `priority` | Lowest dimension; drives the single Start here line | `FRAMING` |
| `lightingIssue` | Dominant lighting problem, used for lighting advice | `NONE` |
| `moves` | You move: actions only the user can do | `[AIM_RIGHT, TILT_UP]` |
| `camera` | Camera can adjust: absolute supported targets, `null` = no change; whole field `null` for a photo | `zoomRatio = 1.8, exposureEv = null` |
| `unsupported` | Controls the score wanted but this camera cannot change | `[]` |
| `targetBox` | Better frame in normalized view coordinates (left, top, right, bottom), `null` if none | `(0.45, 0.00, 1.00, 0.55)` |
| `forPhoto` | `true` for a captured/selected photo (future-shot advice, no camera fix) | `false` |
| `modelVersion` | From the model's calibration | `framesense-mnv3s-baseline-1` |

The score card renders this as **6.7 / 10 · Needs improvement**, *Lighting 9.0 Composition 6.0 Framing 5.2*, and *Start here · Framing: aim a little right, tilt up slightly. Tap Fix it to let the camera help.* It also shows the button **Fix it · 1.8x zoom** and a dashed Better frame over the upper-right part of the view. Details lists *You move: aim a little right, tilt up slightly* and *Camera can adjust: 1.8x zoom*. Room history stores the four scores, `Framing`, the advice sentence, and `ON_DEVICE_FRAMESENSE`.

User-requested Manual or photo results are persisted in Room as `ON_DEVICE_FRAMESENSE`; automatic Live refreshes are transient and are not written to history. Earlier T-06 demo rows remain marked `DEMO_RANDOMIZED`. Scoring never uploads, stores or modifies an image. Manual/Live selection, pause state and the pre-fix camera values use SavedStateHandle; the latest score itself is transient. The Live timer runs only while the activity is resumed, the camera is ready and streaming, Live is selected and unpaused, and no photo view or other operation is active; pausing or leaving cancels the pending score. Captures and imported copies are kept in app-private working storage. Saving a capture to MediaStore is an explicit user action; a separate gallery app may apply its own backup settings.

Planned course requirements: before the first analysis, disclose whether images leave the device and whether a service retains them; explain local image handling and retention choices. Post-shot feedback advises how to improve a future shot; it does not edit the selected image. First-use guidance remains incomplete.

**Analysis route:**

| Route | Purpose | Notes |
|-----|---------|-------|
| On-device FrameSense (`ShotScorer` → `CropRankerScorer` with `CropRankerSpec.FRAMESENSE_BASELINE`) | Score a sampled camera view or a captured/selected photo | `assets/framesense_composition_ranker.onnx` (6.1 MB, SHA-256 `41847adf…70cd8`), input `image [N,3,224,224]`, output `composition_score [N]`; ONNX Runtime CPU, 2 threads, batches of 8; loaded once per process and preloaded at app start. Loading fails with a clear message if the file's input name or shape does not match its spec |
| Cloud AI Compose (`EnhancementClient`) | Optional one-shot framing/EV/focus plan after confirmation | Unchanged; not used for scoring |

## 5. Tech Stack

The table below describes the current implementation, including the T-06 sample UI. The wireframe scoring architecture above remains a planned target. Setup requirements are listed in the [README](./README.md#setup).

| Purpose | Technology |
|---------|------------|
| UI | Kotlin 2.2.21 and native Android Views, including a ViewFlipper-based swipe pager; no Compose UI in the current app |
| Navigation | Activity-coordinated camera/photo sources and Manual/Live sample modes; S01-S12 remain target wireframe states |
| State | AndroidX ViewModel, SavedStateHandle, lifecycle-aware coroutines and an in-memory current ShotScore |
| On-device model | ONNX Runtime Android 1.30.0 (MIT); APK limited to arm64-v8a and x86_64 with compressed native libraries (debug APK about 52 MB before T-21, 69 MB with the OpenCV blend) |
| Local storage | Room score-history metadata, app-private working files and Android MediaStore for user-visible photos |
| Network access | Internet access for optional AI Compose; debug builds can use a configured demo credential, while release builds require a configured backend |
| Camera and build | CameraX 1.5.3; minSdk 29, compile/target SDK 36, Gradle 8.13; Java/Kotlin target 17, Gradle JDK 21 verified locally |
| 360° capture | CameraX with Camera2 interop for the lens facts, and automatic exposure and white balance per shot; the `TYPE_GAME_ROTATION_VECTOR` rotation sensor (falling back to `TYPE_ROTATION_VECTOR`); WorkManager 2.10.1 stitches in the background as a foreground service with notifications (T-25) |
| 360° stitching and viewing | The team's own Kotlin pose and focal alignment (bundle adjustment of matched features since T-22); OpenCV 4.14 (Apache-2.0, static libraries from the OpenCV Android SDK) for SIFT features, exposure, seams and blending through a small C++/JNI library (NDK 27, CMake 3.22.1); OpenGL ES 2.0 for the sphere viewer |

**Build and assets.** The current engineering baseline retains `edu.wisc.cameramate`, minSdk 29, SDK 36 and Java/Kotlin target 17. Earlier builds and Android Studio synchronization used Gradle 8.13 and Gradle JDK 21. The user reports that the updated app ran without an obvious problem; detailed database and cloud request checks remain pending. The starter used a different package and build configuration; the two configurations should not be combined.

The course logo source remains in `docs/assets/icon`. T-05 retains the course launcher resources and references them in the imported manifest; launcher rendering has not been retested. Third-party notices and license files remain with the code.

## 6. Design Decisions

These are planned course product decisions retained from T-04. Some differ from the imported prototype; the explicit gap table below records those differences without silently changing the specification.

| Decision | Alternatives Considered | Reason |
|----------|-------------------------|--------|
| Manual and Live are modes of one camera interface | Separate screens or separate capture flows | Keep capture behavior consistent; Live can pause/resume without leaving the camera |
| Show Lighting, Composition, and Framing scores with one Start here action | Present several equally prominent recommendations | User feedback said several suggestions compete for attention; prioritize one actionable improvement |
| Separate You move advice from Camera can adjust settings | Let the app imply it can solve all composition problems | Physical movement is performed by the user; the app applies only supported exposure or zoom values |
| Use one scoring result contract (`ShotScore`) behind a `ShotScorer` interface, with per-model settings in `CropRankerSpec` | Couple the UI to one provider; hard-code model constants in the scorer | A retrained model changes only the asset and one spec; a different model type adds one `ShotScorer` implementation. The UI and history do not change |
| Score on the phone with the team's FrameSense model (T-09) | Gemini via OpenRouter (already used by AI Compose) | Team decision on 2026-10-31: no upload or per-request cost, works offline, and makes ~3 s Live sampling affordable. Trade-off: the baseline model is weak (test SRCC ≈ 0.15) and only scores composition, so lighting uses rules and all thresholds are provisional |
| One Fix it / Undo button inside the score card | A separate Apply action and a separate Reset in the swipe pager | Team judgement (not yet user-tested): extra buttons make the screen harder for beginners; one button that changes state keeps the action next to the advice it applies |
| Use the system photo picker and save captures only after explicit Save | Broad photo-library access or automatic upload/save | Expose only a selected image and preserve user control over image handling |
| Keep post-shot evaluation as future-shot guidance, not photo editing | Add an automatic retouching workflow | Matches the project specification and keeps pre-shot guidance as the primary feature |
| Overall score aggregation and model route | Rounded mean or calibrated weights; external API or team model | The PDF shows a rounded-mean example, but scoring weights, calibration and the model route remain open decisions |
| Stitch 360° sets on the phone with the team's own pipeline, seeded by the recorded poses (T-18) | OpenCV `Stitcher` on the phone; a laptop backend with Python and OpenCV | Nothing leaves the phone, matching AC-15 and the scoring decision, and the demo works offline. `capture.json` already gives every shot's rotation and the lens FOV, so alignment needs only corrections. No new library, so the APK size is unchanged; OpenCV would add roughly 20–30 MB of native code per ABI, matches features only (ignoring the poses), often fails on plain ceilings, floors and sky, and takes minutes for twenty or more 12 MP shots on mid-range phones. The backend is a stdlib-only local development service with no public deployment (see `code/backend/README.md`) and would need an upload with consent, a running server and a network path from the phone. T-21 later added OpenCV for exposure, seams and blending only, keeping this pipeline's pose alignment (next row) |
| Run AI Beautify on the phone with GPUPixel (skin) + YuNet (landmarks) (T-23) | A hand-written CPU LUT/guided filter (first version); cloud analysis/image generation via OpenRouter; ML Kit; OpenCV `FaceDetectorYN` | The first CPU version looked flat and weak on real selfies. GPUPixel's GPU shader chain gives commercial-grade smoothing/whitening at tens of milliseconds for 2048 px and is Apache-2.0. YuNet already ships for FrameSense/landmarks, so the extra dependency is one 5 MB AAR; no permission or upload is added. On x86_64 the CPU path remains as a fallback. Face slimming and eye enlargement stay subtle and strength-scaled to limit identity change |
| Leave exposure and white balance automatic for every 360° shot, as in the normal camera (T-21) | Lock both at Start (T-18); lock with an exposure bias when the Start view is bright | A phone set on 2026-11-18 was locked facing a bright window, and every shot of the room came out 2–3 stops dark and orange. The normal camera has no such failure, and each shot should look like a normal photo whichever way the user faces at Start. OpenCV's per-shot colour gains and multi-band blending even out the differences: on a synthetic room with a bright window and automatic exposure per shot (0.6–1.5×), the ceiling has no step (1.4) and spreads 4.9 % |
| Use OpenCV's exposure compensation, seam finder and multi-band blender on the phone, fed with the team's aligned poses (T-21) | Improve the Kotlin gains and seams (T-19 code); OpenCV `Stitcher` with feature matching | The second phone test still showed patches and stepped seams on white ceilings and a hard line at the straight-up shot. OpenCV's compensator and blender are widely used and need only the geometry we already have. Feature matching is skipped, because it fails on plain ceilings and the recorded poses are better there. Linked statically, only the parts used are kept: `libcameramate_stitch.so` is 3.9 MB for arm64-v8a and 20 MB for x86_64, and the debug APK grows from 53 MB to 69 MB; the course sets no size limit |
| Walk-through from 360° spots with floor markers and a zoom-and-fade step (T-25) | Depth from a monocular model and a 3D mesh per spot; image matching between spots to place them | Shows the walk-in idea now with what the app already has. Depth (an open model such as Depth Anything V2 Small through the bundled ONNX Runtime) can be added later for smoother steps; aiming at the floor gives position without any model |
| Line shots up from matched features with a bundle adjustment (T-22) | A parallax check before each shot (tried first on T-22); one cross-correlation shift per overlap only; OpenCV's own stitching pipeline | The 2026-11-18 and 2026-11-19 phone sets showed the phone barely moved between shots (0.05°–0.5° left after fitting each pair with a rotation alone), while the recorded directions were 2–6° off. The parallax check measured mismatches, not movement, because its matching trusted those directions. Matching features without trusting them, then solving all shots at once, removed most of the error on matched pairs; OpenCV's pipeline estimates poses from images alone and would throw away the sensor directions that plain overlaps still need |
| Read the shot pose when the exposure starts (T-22) | The pose when the shot is triggered | The phone vibrated at the trigger and users turned away before the exposure; the pose and the photo then differ. The delay and the turn are recorded so a phone test can measure them |
| Choose seams with graph cuts and blend brightness over a wide band (T-19) | A seam halfway between frame centres with an 8-pixel blend (T-18) | The first phone test showed hard brightness steps and furniture cut in half; seams should run where shots agree and brightness should change gradually |
| Show 360° photos in the team's own OpenGL ES sphere viewer (T-20) | A WebView with a JavaScript viewer; a third-party panorama library | No network access or new dependency; the sphere uses the stitcher's layout directly, and motion mode reads the same rotation sensor as capture |
| Reopen older 360° photos through the system photo picker and an app-private copy (T-20) | Storage permission to browse the gallery | Only the chosen photo is shared with the app, as in the photo-selection decision above |
| Stitch in a background queue and keep every set in a 360° album (T-25) | Stitch on a result page and cancel when the user leaves (T-18 to T-22) | Users had to wait on the result page, and leaving it, a mis-tap or a call lost the photo and left sets with no way back to them. A queue that survives leaving the screen, plus an album whose state comes from the set folders, means nothing is waited on or lost |
| No shot straight up or down; fill the caps around the poles after stitching (T-25) | Keep the straight-down shot; mask the photographer out of it | The straight-down shot always showed the photographer's legs and feet. The rings already reach about 13° from each pole with the main lens, and a soft fill there is what many 360° cameras show; masking needs a person detector and still leaves a hole |
| Export ZIPs to the cache and remove them after six hours (T-25) | Keep a ZIP next to the shots (T-18); stream the ZIP through a pipe | A ZIP next to the shots doubled the set's size for good. Receiving apps often need a file with a known size they can read more than once, which a pipe does not give; the system clears the cache only when storage runs low, so the app removes old exports itself and reuses a fresh one |

### Analysis service decision

**Scoring (T-09, 2026-10-31):** the team chose its own FrameSense model, run on the phone, over a cloud vision API. Frames used for scoring never leave the device and are not stored; only the score metadata of user-requested results is written to Room. The model is the experimental GAICv2 baseline from the separate FrameSense project (official test split: MAE 0.635, mean per-image SRCC 0.149). Scores are guidance, not an objective photography standard, and the card says the model is experimental. Improving the model means retraining and replacing the ONNX asset; the `ShotScore` contract and UI do not change.

**Replacing the model.** All model-specific values live in `code/app/src/main/java/edu/wisc/cameramate/data/ml/CropRankerSpec.kt`.

| New model | What to change |
|---|---|
| Same FrameSense architecture, retrained (exported with `framesense/scripts/export.py`) | Replace the `.onnx` file in `app/src/main/assets`. In its spec, update `modelVersion` and re-check `rawLow`/`rawHigh` against the new output range (score a few dark, ordinary and well-composed photos). Update the SHA-256 in `THIRD_PARTY_NOTICES.md` |
| Different backbone, still "one crop in, one score out" | Add the asset and a new `CropRankerSpec` (input name, size, mean/std, calibration). Point `CropRankerSpec.CURRENT` at it |
| Different model type, e.g. the FrameSense context-aware ranker (full image plus box list, ROIAlign) | Write a new `ShotScorer` implementation that feeds the image and the `ShotScoring.candidates()` boxes and returns `ShotScoring.assemble(...)`. Return it from `ShotScorers.get`. First confirm the exported ONNX graph, including RoiAlign, runs in ONNX Runtime |
| Model that predicts lighting or framing directly | Additionally change how `ShotScoring.assemble` combines dimensions; `ShotScore` and the UI stay the same |

Run `testDebugUnitTest` afterwards: `CropRankerSpecTest` checks that the asset named by `CURRENT` exists. The input/output shape check runs when the app first loads the model.

**AI Compose** sends a camera preview frame to the configured service after confirmation; the prototype uses OpenRouter/Gemini. The debug build can use a configured demo credential; release builds require a configured HTTPS backend. Captured photos and Room history remain on the device. A user's separate gallery or backup app may synchronize a photo the user explicitly saves to Photos.

### Current prototype differences

| Planned course behavior | Current implementation |
|---|---|
| Overall and dimension scores | On-device FrameSense scores (T-11); calibration constants are provisional and the baseline model is weak |
| Manual/Live scoring guidance | Manual scores on request; Live rescores about every 3 s with pause/resume; leaving or pausing stops inference |
| Separate apply action after guidance | One Fix it / Undo button applies or reverts the supported zoom/EV; AI Compose remains a separate cloud action |
| Unsaved capture preview before saving | Capture stays in app-private storage; user can explicitly save to Photos |
| Post-shot advice without editing | Photo score with "Next time" advice; the original is never modified; optional enhancement creates separately selectable copies; optional on-device beauty creates a separate `_beautified` copy (T-23) |
| First-use analysis privacy explanation | The score card states that scoring is on-device; the first-use setup screen (AC-01) is not implemented |

The specification remains the planned target. Importing the prototype does not mark these criteria complete or silently revise the final scope. Product decisions and follow-up tasks must resolve the differences.
