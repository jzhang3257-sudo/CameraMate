# Camera implementation references

CameraMate studies and adapts permissively licensed CameraX patterns. It is not a complete fork of either application.

## Google Jetpack Camera App
- Repository: https://github.com/google/jetpack-camera-app
- Reviewed commit: 339fe6881be23f1cdd754f42a012ea643b1ed2cd
- License: Apache-2.0; see licenses/Apache-2.0.txt.
- Copyright (C) 2025 The Android Open Source Project.
- Reviewed files: core/camera/src/main/java/com/google/jetpackcamera/core/camera/FocusMetering.kt and CameraSession.kt.
- Applied patterns: capability-checked FocusMeteringAction, asynchronous focus result, cancellation, transient zoom/exposure controls distinct from camera binding.
- CameraMate modifications: native Views rather than Compose; AI-selected view coordinates and automatic pre-capture control application; existing image editing kept separate.

## camerax-android
- Repository: https://github.com/arindamxd/camerax-android
- Reviewed commit: 7c36352e19c6ef6604a6df8f3f4c613d6133a186
- License: Apache-2.0; same license text above.
- Reviewed file: app/src/main/java/com/arindam/camerax/data/camera/CameraSession.kt.
- Applied patterns: PreviewView.meteringPointFactory mapping, AF/AE metering, capability-clamped zoom and exposure, capture flash selection.
- CameraMate adds awaited device results and strict manufacturer-service plans rather than using requested values as proof of application.

EV Cam was evaluated but its checked-out commit had no standalone license file. No implementation is copied from that candidate.

The downloaded reference repositories are development-only and excluded from the APK and Git through tmp/.
