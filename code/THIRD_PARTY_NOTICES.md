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

# On-device scoring

## ONNX Runtime
- Artifact: com.microsoft.onnxruntime:onnxruntime-android:1.30.0 (Maven Central), bundled in the APK.
- Repository: https://github.com/microsoft/onnxruntime
- License: MIT. Copyright (c) Microsoft Corporation.

## FrameSense composition model
- Asset: app/src/main/assets/framesense_composition_ranker.onnx (SHA-256 41847adf2b1754993d55b4e3c90207ac80073cc6b7646cbe4d90d38049970cd8).
- Trained by the team's separate FrameSense project from torchvision's ImageNet-pretrained MobileNetV3-Small (BSD-3-Clause) on the GAICv2 grid-anchor cropping dataset.
- GAICv2 was released by its authors for research use; check its terms before any non-course distribution of the model.

## YuNet face detector (AI Beautify)
- Asset: app/src/main/assets/face_detection_yunet_2023mar.onnx (227 KB, SHA-256 8f2383e4dd3cfbb4553ea8718107fc0423210dc964f9f4280604804ed2552fa4).
- Source: https://github.com/opencv/opencv_zoo/tree/main/models/face_detection_yunet (OpenCV Zoo).
- License: MIT (model directory LICENSE); Copyright (c) 2020 Shiqi Yu <shiqi.yu@gmail.com>.
- Used unchanged through the existing ONNX Runtime Android build for on-device face boxes and five landmarks. No OpenCV `FaceDetectorYN` Java/C++ code is linked into the app.
- Test portraits are not committed. The instrumented beauty test uses a synthetic skin-tone oval; any real phone-calibration portraits must be CC0, self-owned or otherwise cleared before being recorded in docs/TESTING.md.

## GPUPixel beauty engine (AI Beautify)
- Artifact: app/libs/gpupixel-release.aar, GPUPixel v1.3.1 for Android (SHA-256 c5fadeb934227d55c2c552b7f4d38e8b46200a545bafdcf541929aa2494b03fa).
- Source: https://github.com/pixpark/gpupixel · documentation: https://gpupixel.pixpark.net/guide/intro
- License: Apache-2.0; see licenses/Apache-2.0.txt. Copyright the GPUPixel authors.
- Bundled native libraries: libgpupixel.so and libmars-face-kit.so (arm64-v8a and armeabi-v7a), plus lookup/makeup textures and the Mars-Face models face_det.mars_model / face_align.mars_model. CameraMate uses GPUPixel's BeautyFaceFilter for smoothing/whitening and does not invoke the bundled Mars-Face detector; YuNet supplies the five landmarks. The Mars-Face model files do not carry a separate license file inside the AAR; their terms should be reviewed before any non-course distribution.
- The AAR has no x86_64 native libraries. The app keeps a CPU fallback for the x86_64 emulator and for devices where GPUPixel initialization fails.

# 360° stitching

## OpenCV
- Artifact: OpenCV 4.14.0 Android SDK (`opencv-4.14.0-android-sdk.zip` from the GitHub release, SHA-256 e8cfaf2e51f2e2127a6ede91718d1ef7587f8b6e62db922816e7c33a1f1116a7), downloaded at build time; its static libraries (core, imgproc, features2d, flann, calib3d, stitching and their bundled third-party libraries) are linked into `libcameramate_stitch.so`.
- Repository: https://github.com/opencv/opencv
- License: Apache-2.0; see licenses/Apache-2.0.txt. Copyright the OpenCV authors (see the repository's LICENSE and COPYRIGHT files).
- Used from `app/src/main/cpp/sphere_blend.cpp`: `cv::detail::ChannelsCompensator`, `GraphCutSeamFinder` and `MultiBandBlender`, plus core and imgproc. No OpenCV source is copied.

# Film rolls

## RawTherapee Film Simulation Collection
- Artifact: `HaldCLUT.zip` version 2015-09-20 from https://rawtherapee.com/shared/HaldCLUT.zip (MD5 4742e362a70c1a1c0fb9042a17d285e1), used at development time only; the zip is not in Git or the APK.
- Authors: Pat David, Pavlov Dmitry, Michael Ezra.
- License: CC BY-SA 4.0, https://creativecommons.org/licenses/by-sa/4.0/.
- Six Hald CLUTs were resampled from level 12 to 33³ by `tools/film_luts/haldclut_to_lut.py` and ship in `app/src/main/assets/film_luts/`, which stay under CC BY-SA 4.0; that folder's LICENSE.md lists each file's source. The app shows the credit in Settings > Film looks.
- The collection's trademark disclaimer applies: film names only say which stock a table approximates; there is no affiliation with or endorsement by the trademark owners.

# Walk In modeling

## Brush
- Repository: https://github.com/ArthurBrussee/brush, pinned at 3edecbb2fe79d3e2c87eeab85b15e0b1dd10d486 (0.3.0).
- License: Apache-2.0. Copyright the Brush authors. See licenses/Apache-2.0.txt.
- CameraMate bundles a modified Android build. The patches in walk-in/ adapt file import and model export and add first-person navigation.
- The build also backports Vulkan semaphore handling from gfx-rs/wgpu#10677, frees wgpu's cached Vulkan framebuffers and temporary views when a command encoder is reset, and limits CubeCL reduction workgroups to the GPU's reported limits. Both dependencies are available under Apache-2.0.

## COLMAP and its dependencies
- Built from source by `walk-in/build-colmap.ps1` into `libwalkin_colmap.so`, which places the frames of a Walk In video on the device. The licence texts ship in licenses/walk-in-colmap.txt.
- COLMAP 4.2.1 (https://github.com/colmap/colmap, bd1fcf654d2dd8fefa1466999c190a246f83f4b9): BSD-3-Clause, copyright ETH Zurich and UNC Chapel Hill. `walk-in/colmap-android.patch` builds it without OpenImageIO, CHOLMOD, Metis and OpenGL; `walk-in/colmap/bitmap_stb.cc` replaces its `sensor/bitmap.cc`. Its bundled VLFeat (BSD-2-Clause, Andrea Vedaldi, Brian Fulkerson and the VLFeat team) provides SIFT.
- COLMAP's vocabulary tree `vocab_tree_faiss_flickr100K_words32K.bin` from its 3.11.1 release (BSD-3-Clause, as COLMAP), downloaded by the same script into the app's assets for loop detection.
- Fetched by COLMAP's build: PoseLib (BSD-3-Clause, Viktor Larsson and contributors) and faiss 1.14.1 (MIT, Meta Platforms).
- Ceres Solver 2.2.0: BSD-3-Clause, Google Inc. glog 0.7.1: BSD-3-Clause, Google Inc. OpenBLAS 0.3.30: BSD-3-Clause, the OpenBLAS project, including its C translation of LAPACK (BSD-3-Clause, the University of Tennessee and others).
- Eigen 3.4.0: MPL-2.0, used unmodified; its source is at https://gitlab.com/libeigen/eigen/-/tree/3.4.0. Boost 1.87.0 headers: Boost Software License 1.0. SQLite 3.50.4: public domain. stb (904aa67e1e2d1dec92959df63e700b166d5c1022): MIT or public domain, Sean Barrett.
- LLVM's OpenMP runtime `libomp.so` from Android NDK r27 (27.0.12077973), which COLMAP and faiss run on; `walk-in/build-colmap.ps1` copies it unmodified beside `libwalkin_colmap.so` and it ships in the APK. Apache-2.0 with LLVM Exceptions (see licenses/Apache-2.0.txt), with parts under the legacy University of Illinois/NCSA licence; both are in licenses/walk-in-colmap.txt. Copyright the LLVM project contributors.

## OpenCV for Android
- Artifact: `org.opencv:opencv:4.14.0` from Maven Central, the same release as the 360° blend's SDK.
- License: Apache-2.0; see licenses/Apache-2.0.txt. Copyright the OpenCV authors.
- Used unchanged from `com.splats.app.VideoDataset` to rotate, scale and save the decoded video frames.

## JavaCV, JavaCPP and FFmpeg
- Artifacts: `org.bytedeco:javacv:1.5.14`, `org.bytedeco:javacpp:1.5.14` and `org.bytedeco:ffmpeg:8.1.2-1.5.14` from Maven Central, with their arm64 and x86_64 Android libraries.
- JavaCV and JavaCPP: Apache-2.0 (see licenses/Apache-2.0.txt), or GPLv2 with the Classpath exception. Copyright Samuel Audet and contributors.
- FFmpeg: the preset's LGPL build (not the `ffmpeg-gpl` variant), LGPL-2.1-or-later, https://ffmpeg.org/legal.html. Its libraries are bundled unmodified as separate shared libraries.
- Only JavaCV's `FFmpegFrameGrabber` is used, to decode camera videos the device's decoders refuse.

## Ubuntu font
- File: `Ubuntu-Light.ttf`, egui's default font (`epaint_default_fonts`, already part of the Walk In native library), copied to `app/src/main/res/font/walk_in_ubuntu_light.ttf` so scan mode's Android views use Walk In's font.
- License: Ubuntu Font Licence 1.0, copyright Canonical Ltd; the text ships in `app/src/main/assets/fonts/UBUNTU-FONT-LICENCE.txt`.

## GameActivity
- Artifact: `androidx.games:games-activity:2.0.2` from Google's Maven repository.
- License: Apache-2.0; see licenses/Apache-2.0.txt. Copyright The Android Open Source Project.
- Hosts the Walk In screen for Brush's native code.
