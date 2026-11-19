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
- **Reset** restores 1x, 0 EV and continuous autofocus.
- **Take photo** captures into app-private storage; choose **Save to Photos** to add it to the system gallery.
- **Choose photo** copies a selected image into app-private working storage without requiring camera access.
- Resume the most recent working photo; retain selection and camera settings across activity recreation.
- Display short advice and progress/cancellation controls instead of raw JSON or provider configuration.
- **360°** (in Camera controls) plans shots over the whole sphere and takes each one automatically when the phone points at the next dot and is held steady, with Undo; each shot is exposed automatically, as in the normal camera.
- **Make 360° photo** stitches a complete set on the phone into a 4096 × 2048 photo with Photo Sphere metadata; **Save to Photos** and **Share** are explicit actions, and the shots can be shared as a ZIP.
- **View in 360°** and **Open 360° photo** show a 360° photo as a sphere to look around by dragging, pinching or moving the phone.

## Storage and cloud composition

AI Compose requires Internet access and sends a preview frame only after confirmation. For a debug build, configure `OPENROUTER_API_KEY` in the environment or `backend/.env`. The debug credential is embedded in the APK, so do not distribute it. Release builds require a configured HTTPS backend. Captured photos stay in app-private storage until the user chooses Save to Photos; separate gallery apps may back them up. Scoring runs on the phone and never uploads or stores the frame; Manual and photo results are saved in the local Room history, Live refreshes are not. 360° shots, stitched photos and opened 360° photos stay in app-private `files/panoramas/` and are not uploaded. The FrameSense model is an experimental baseline and its thresholds are provisional.

## Build and run

Requires Android 10+ on the phone, JDK 17, Android SDK 36 and Gradle 8.13 (wrapper included).
The 360° blend (T-21) and feature matching (T-22) are native code: Gradle installs NDK 27 and CMake 3.22.1 through the SDK manager if they are missing, and the first build downloads the OpenCV 4.14.0 Android SDK (about 320 MB) into `code/.opencv/`, checking its SHA-256. Later builds reuse it.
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
The app cannot move the phone or change the original optics of an imported photo.
Postprocessed JPEGs have a maximum long edge of 2048 pixels; imports are limited to 40 MB.
Working images remain in app-private storage until app data is cleared or the app is uninstalled.
No video, RAW capture, manual ISO/shutter controls, continuous AI streaming or public backend deployment is included.

360° capture and stitching ran on a team phone from 2026-11-16 to 2026-11-18; T-21 fixed brightness, and T-22 lines shots up from matched features, which removed most misaligned seams when phone sets were re-stitched on the emulator. Seams over plain ceilings can still step. The emulator's virtual camera reports the wrong field of view, so 360° quality must be judged on a phone. See [docs/TESTING.md](../docs/TESTING.md).

## References

Camera-control patterns were adapted from Google's Jetpack Camera App and arindamxd/camerax-android,
both Apache-2.0. See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) and [license text](licenses/Apache-2.0.txt).
See the course specification and design.md in the parent course project for scope and architecture.
