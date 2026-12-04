# CameraMate

An Android camera prototype with on-device FrameSense scoring, cloud AI Compose and photo enhancement, and 360° capture, stitching and viewing.

## Version 0.1 snapshot

This Git milestone is named **Version 0.1**. The installed Android demo retains its existing
package version **0.4 (versionCode 4)**. See [CHANGELOG.md](CHANGELOG.md) for the complete milestone description.

## Features

- Manual, Live (about every 3 s) and photo scoring with the FrameSense ONNX model on the phone: overall 0-10, Lighting/Composition/Framing, one Start here action, and a dashed "Better frame" on the viewfinder.
- **Fix it** applies the supported zoom/EV from the latest score in one tap; the same button then offers **Undo fix**.
- Live CameraX preview, front/rear camera switching, tap-to-focus and AF/AE metering.
- Device-supported zoom presets, pinch-to-zoom, exposure-compensation steps, flash modes and composition grid.
- AI Compose asks for confirmation before sending a preview frame to OpenRouter/Gemini.
- **Enhance photo** asks for confirmation, then uploads a preview to create Natural, Vivid and Cinematic versions shown next to the original; the selected version can be saved and the original is never changed.
- **AI Beautify** sits next to Enhance. After an explicit confirmation it uploads one preview to OpenRouter/Gemini for a strict JSON region plan (face/smoothing/protect polygons, blemish boxes and strengths); the phone then renders the smoothing, whitening, lip/eye and subtle shaping locally. A before/after divider offers Natural/Balanced/Strong strengths and saves a separate `..._beautified.jpg`; the original is never changed. An **On-device only** option keeps the GPUPixel/CPU path and uploads nothing. AI analysis needs network and a configured OpenRouter credential; GPUPixel remains bundled as a 5 MB fallback AAR.
- **Reset** restores 1x, 0 EV and continuous autofocus.
- **Take photo** captures into app-private storage; choose **Save to Photos** to add it to the system gallery.
- **Choose photo** copies a selected image into app-private working storage without requiring camera access.
- Resume the most recent working photo; retain selection and camera settings across activity recreation.
- Display short advice and progress/cancellation controls instead of raw JSON or provider configuration.
- **360°** (in Camera controls) plans shots over the whole sphere and takes each one automatically when the phone points at the next dot and is held steady, with Undo; each shot is exposed automatically, as in the normal camera.
- **Make 360° photo** stitches a complete set on the phone into a 4096 × 2048 photo with Photo Sphere metadata; **Save to Photos** and **Share** are explicit actions, and the shots can be shared as a ZIP.
- **View in 360°** and **Open 360° photo** show a 360° photo as a sphere to look around by dragging, pinching or moving the phone.

## Storage and cloud composition

AI Compose requires Internet access and sends a preview frame only after confirmation. For a debug build, configure `OPENROUTER_API_KEY` in the environment or `backend/.env`. The debug credential is embedded in the APK, so do not distribute it. Release builds require a configured HTTPS backend. Captured photos stay in app-private storage until the user chooses Save to Photos; separate gallery apps may back them up. AI Beautify keeps its 720 px previews, `beautify.json` and the AI `advice.json` under `edits/<uuid>/beautify/`, and only an explicit save writes a 2048 px `_beautified` copy to Photos. The AI analysis uploads one preview after confirmation; the on-device-only option does not. Scoring runs on the phone and never uploads or stores the frame; Manual and photo results are saved in the local Room history, Live refreshes are not. 360° shots, stitched photos and opened 360° photos stay in app-private `files/panoramas/` and are not uploaded. The FrameSense model is an experimental baseline and its thresholds are provisional.

## Build and run

Requires Android 10+ on the phone, JDK 17, Android SDK 36 and Gradle 8.13 (wrapper included).
The AI Beautify GPU engine is the committed `app/libs/gpupixel-release.aar` (Apache-2.0, arm64/armeabi-v7a). It needs no download. The x86_64 emulator has no matching native libraries and automatically uses the CPU beauty fallback; judge the GPU result on a phone. The 360° blend (T-21) and feature matching (T-22) are native code: Gradle installs NDK 27 and CMake 3.22.1 through the SDK manager if they are missing, and the first build downloads the OpenCV 4.14.0 Android SDK (about 320 MB) into `code/.opencv/`, checking its SHA-256. Later builds reuse it.
Open this folder in Android Studio, configure the local SDK/JDK, and run the `app` debug configuration.

```powershell
./build.ps1 -JavaHome C:/path/to/jdk17 assembleDebug testDebugUnitTest lintDebug detekt ktlintCheck
python -m unittest discover -s backend -v
```

The APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.
The optional backend is used only when a service URL is configured; the default debug route calls OpenRouter directly.

## Architecture

- `CameraSession`: camera lifecycle, capabilities, focus, zoom, EV, flash and capture.
- `CameraScreen`, `CameraControls`, `ViewfinderOverlay`: preview, controls, gestures and feedback.
- `MainActivity`, `SessionViewModel`: workflows, lifecycle cancellation and retained user choices.
- `CameraMateDatabase`, `AnalysisHistoryRepository`: on-device score-history metadata.
- `ShotScorer`, `CropRankerScorer`, `CropRankerSpec`: on-device inference and the per-model settings (see "Replacing the model" in the project design.md).
- `ShotScoring`, `ShotScore`, `ScoreText`: scoring rules, result contract and wording.
- `DirectAiRequest`, `EnhancementClient`: configured cloud requests and response validation for AI Compose.
- `ComposePlan`, `AdjustmentPlan`, `StrictJson`: strict parsing, schemas and numeric validation.
- `CompositionGeometry`: subject coordinate remapping and letterbox exclusion.
- `ImagePipeline`, `PhotoImport`, `PhotoPreview`, `PhotoStorage`: image decoding, editing, comparison and export.
- `FaceDetector`, `FaceDetectionSpec`, `YuNet`: on-device YuNet face detection, prior decoding and NMS for AI Beautify.
- `BeautifyAdviceClient`, `BeautifyAdvice`, `DirectAiRequest`: the confirmed cloud region-planner call and strict JSON contract.
- `GpupixelBeautifier`: on-device-only/fallback GPUPixel BeautyFaceFilter bridge.
- `SkinMask`, `GuidedFilter`, `BeautifyCurves`, `BeautifyQuality`, `BeautifyPipeline`, `BeautifyPlan`, `BeautifyComparison`: region rasterization, detail-preserving smoothing, lip/eye/warp, quality gate and before/after view.
- `SphereCaptureActivity`, `SphereGuideOverlay`, `PanoramaCamera`, `SpherePanorama`, `PanoramaStorage`: 360° shot plan, guided capture and the shot-set files.
- `SphereStitcher`, `SphereSeams`, `PanoramaStitching`, `PanoramaXmp`: on-phone 360° stitching, seam choice and Photo Sphere metadata.
- `PanoramaViewerActivity`, `SphereRenderer`, `SphereView`: OpenGL ES 360° viewer.
- `backend/`: historical Python service, schemas and contract tests; available for the app when configured.

## Validation and limits

On 2026-10-19, an earlier cloud-enabled 0.4 demo was built and installed on OnePlus 13R. With both computer servers
stopped and no ADB reverse, a direct AI request applied 1.5x zoom, +0.6667 EV (device-quantized)
and confirmed subject focus. 42 Kotlin unit tests, ktlint, detekt and Android lint passed.
Photo import, postprocessing and export were also exercised in earlier device iterations;
the earlier direct photo-enhancement route had not had a separate real-provider device run.
Pixel 10 and other devices remain untested.

Those historical checks do not validate the current build. The user reports the updated app ran without an obvious problem; database persistence and a real Gemini request still need dedicated verification. Zoom changes framing through the logical camera;
optical lens switching or a precise millimeter focal length is not guaranteed. Hardware determines focus distance.
The app cannot move the phone or change the original optics of an imported photo. AI Beautify detects faces on-device; profile or heavily occluded faces may fall back to a light skin/centre finish, and its strengths and quality thresholds still need real-portrait calibration. The GPUPixel raw filter processes 2048 × 1268 in 47–109 ms on the arm64 emulator, but the complete 2048 save path (decode + YuNet + GPU + CPU warp + encode) has not yet been timed on a phone.
Postprocessed JPEGs have a maximum long edge of 2048 pixels; imports are limited to 40 MB.
Working images remain in app-private storage until app data is cleared or the app is uninstalled.
No video, RAW capture, manual ISO/shutter controls, continuous AI streaming or public backend deployment is included.

AI Beautify was exercised on the Pixel_10 API 37 emulator and a CPH2647 phone (Android 15, API 35) on 2026-11-18. The earlier CPU pipeline (`BeautifyFlowTest`, 2 tests) loaded YuNet, produced the no-face fallback, wrote 720/2048 px files, the `_beautified` MediaStore name and the unchanged original; on the phone, Balanced and Strong passed the quality gate, the before/after toggle and rotation restore worked, and saves appeared as `CameraMate_*_beautified.jpg`. A temporary 2048 × 1536 CPU run took 815 ms for the preview and 1527 ms for the full render. The A1 GPU integration (`GpupixelBeautifier`) was then tested on the arm64 emulator with the user's portrait: GPUPixel initialized, the GPU skin pass produced skinDifference 29.5 at Balanced and 33.0 at Strong, and the hybrid preview took 0.6–0.9 s on the emulated GPU. A real-phone GPU run still needs the same before/after/save check; deep/medium skin, glasses/multiple faces, a 12 MP portrait save and TalkBack remain. The x86_64 CPU fallback is untested on an x86_64 emulator.

360° capture and stitching ran on a team phone from 2026-11-16 to 2026-11-18; T-21 fixed brightness, and T-22 lines shots up from matched features, which removed most misaligned seams when phone sets were re-stitched on the emulator. Seams over plain ceilings can still step. The emulator's virtual camera reports the wrong field of view, so 360° quality must be judged on a phone. See [docs/TESTING.md](../docs/TESTING.md).

## References

Camera-control patterns were adapted from Google's Jetpack Camera App and arindamxd/camerax-android,
both Apache-2.0. See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) and [license text](licenses/Apache-2.0.txt).
See the course specification and design.md in the parent course project for scope and architecture.
