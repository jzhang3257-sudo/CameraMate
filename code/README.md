# CameraMate

An Android camera with AI-assisted composition before capture and independent photo enhancement afterward.

## Version 0.1 snapshot

This Git milestone is named **Version 0.1**. The installed Android demo retains its existing
package version **0.4 (versionCode 4)**. See [CHANGELOG.md](CHANGELOG.md) for the complete milestone description.

## Features

- Live CameraX preview, front/rear camera switching, tap-to-focus and AF/AE metering.
- Device-supported zoom presets, pinch-to-zoom, exposure-compensation steps, flash modes and composition grid.
- **AI compose** analyzes the current viewfinder and applies zoom, AI-selected subject focus and EV automatically.
  Subject coordinates are remapped after zoom; applied values and focus outcomes come from CameraX results.
- **Reset** restores 1x, 0 EV and continuous autofocus.
- **Take photo** captures and saves the original to the CameraMate album in Photos.
- **Choose photo** imports an existing image for editing without requiring camera access.
- **Enhance photo** adjusts saturation, contrast, brightness and warmth without changing live camera settings.
- Compare **Original / Enhanced**, return to **Live camera**, and save the selected version without overwriting the original.
- Resume the most recent working photo; retain selection and camera settings across activity recreation.
- Display short advice and progress/cancellation controls instead of raw JSON or provider configuration.

## Standalone student demo

The default debug build calls OpenRouter over HTTPS directly from the phone using
`google/gemini-2.5-flash`. AI compose and photo enhancement need internet access but no computer,
USB forwarding or hotspot server.

A demo credential is injected at build time from `OPENROUTER_API_KEY` or an ignored
`backend/.env` file. Copy [backend/.env.example](backend/.env.example) and configure it locally.
Credentials, generated APKs and machine-specific settings are not included in this repository.
The credential is recoverable from a built demo APK; this is a classroom distribution configuration.
Release builds contain no demo credential and use the optional HTTPS backend instead.

## Build and run

Requires Android 10+ on the phone, JDK 17, Android SDK 36 and Gradle 8.13 (wrapper included).
Open this folder in Android Studio, configure the local SDK/JDK, provide the demo credential,
and run the `app` debug configuration.

```powershell
./build.ps1 -JavaHome C:/path/to/jdk17 assembleDebug testDebugUnitTest lintDebug detekt ktlintCheck
python -m unittest discover -s backend -v
```

The APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.
For optional backend operation, see [backend/README.md](backend/README.md).
Set `-PcameraMateDebugServiceUrl=http://127.0.0.1:8765/` and use USB forwarding for the local backend.
Release backend URLs use `-PcameraMateServiceUrl=https://your-service.example/`.

## Architecture

- `CameraSession`: camera lifecycle, capabilities, focus, zoom, EV, flash and capture.
- `CameraScreen`, `CameraControls`, `ViewfinderOverlay`: preview, controls, gestures and feedback.
- `MainActivity`, `SessionModel`: workflows, lifecycle cancellation and retained user choices.
- `DirectAiRequest`, `EnhancementClient`: prompts, structured requests, bounded responses and cancellable transport.
- `ComposePlan`, `AdjustmentPlan`, `StrictJson`: strict parsing, schemas and numeric validation.
- `CompositionGeometry`: subject coordinate remapping and letterbox exclusion.
- `ImagePipeline`, `PhotoImport`, `PhotoPreview`, `PhotoStorage`: image decoding, editing, comparison and export.
- `backend/`: optional Python service, schemas and contract tests.

## Validation and limits

On 2026-10-19, the 0.4 demo was built and installed on OnePlus 13R. With both computer servers
stopped and no ADB reverse, a direct AI request applied 1.5x zoom, +0.6667 EV (device-quantized)
and confirmed subject focus. 42 Kotlin unit tests, ktlint, detekt and Android lint passed.
Photo import, postprocessing and export were also exercised in earlier device iterations;
the latest direct photo-enhancement route has not had a separate real-provider device run.
Pixel 10 and other devices remain untested.

Zoom changes framing through the logical camera; optical lens switching or a precise millimeter
focal length is not guaranteed. AI chooses the focus subject; hardware determines focus distance.
The app cannot move the phone or change the original optics of an imported photo.
Postprocessed JPEGs have a maximum long edge of 2048 pixels; imports are limited to 40 MB.
Working images remain in app-private storage until app data is cleared or the app is uninstalled.
No video, RAW capture, manual ISO/shutter controls, continuous AI streaming or public backend deployment is included.

## References

Camera-control patterns were adapted from Google's Jetpack Camera App and arindamxd/camerax-android,
both Apache-2.0. See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) and [license text](licenses/Apache-2.0.txt).
See the course specification and docs/design.md in the parent course project for scope and architecture.
