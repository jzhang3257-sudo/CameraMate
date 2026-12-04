<img src="./docs/assets/icon/icon.png" alt="CameraMate icon" width="96">

# CameraMate

CameraMate is an Android photography assistant that helps beginners improve their photos with scores and practical guidance for lighting, composition, and framing.

Manual, Live and photo scoring run the team's experimental FrameSense model on the phone; frames are not uploaded or stored. **Fix it** applies the suggested zoom/EV in one tap, and **Undo fix** restores the previous settings. AI Compose uses OpenRouter/Gemini after user confirmation; its preview frame is uploaded. **Enhance photo** also asks first, then uploads a preview to create Natural, Vivid and Cinematic versions next to the unchanged original. **AI Beautify** sits beside it: after a confirmation, one preview is analyzed in the cloud for face/region and strength JSON, then the actual smoothing, whitening, lip/eye and subtle shaping render on the phone. The original is never changed, and an On-device-only option uses the local GPU/CPU path without uploading. **360°** guides the user through a full sphere of shots, stitches them on the phone into one 360° photo, and shows it in an in-app viewer; nothing is uploaded.

**Start here:** [INDEX](./INDEX.md)

## Team

| Name | Wisc Email |
|------|------------|
| Bowen Zheng | bzheng79@wisc.edu |
| Chunyu Song | csong222@wisc.edu |
| Jingqi Xu | jxu744@wisc.edu |
| Junkai Zhang | jzhang3257@wisc.edu |

**Milestone roles:** [docs/ROLES.md](./docs/ROLES.md)

## Repository Layout

Project documents are at the root of this repository. All app source code is in the `code/` folder.

```
README.md, INDEX.md, spec.md, design.md, plan.md
docs/     Supporting documents and assets
code/     App source code
```

## Setup

| Item | Detail |
|------|--------|
| Development tools | Android Studio and Gradle 8.13; Gradle JDK 21 verified locally; Java/Kotlin target 17 |
| Language and SDK | Kotlin 2.2.21, native Android Views, CameraX, Android SDK 36 |
| Target platform | Android 10 (API 29) or higher, emulator or physical device |
| Native 360° features and blending | NDK 27 and CMake 3.22.1, installed by Gradle if missing; the first build downloads the OpenCV 4.14.0 Android SDK (about 320 MB) into `code/.opencv/` and needs network access once |

1. Clone this repository, using the **Clone** button on its GitLab page to copy the URL: `git clone https://git.doit.wisc.edu/cdis/cs/courses/cs407/fa2026/teams/T_30/T_30-project.git`
2. Open the `code/` folder (not the repository root) in Android Studio, configure the Android SDK, and select JDK 21 as the Gradle JDK before syncing.
3. Camera controls and on-device scoring run without a network (the model ships in the APK; it runs on arm64 phones and the x86_64 emulator). AI Compose requires network access and a configured service or demo credential. See [code/README.md](./code/README.md).
4. Select an emulator or connected Android device and click **Run** for the `app` configuration.

## Checks

Run these checks from the `code/` folder with a compatible Gradle JDK. Build, test and device results for each task are recorded in [docs/TESTING.md](./docs/TESTING.md).

| Check | Command |
|-------|---------|
| Build | `.\gradlew.bat assembleDebug` |
| Unit tests | `.\gradlew.bat testDebugUnitTest` |
| UI tests | `.\gradlew.bat connectedDebugAndroidTest` |
| Lint | `.\gradlew.bat lintDebug` |

To confirm the app meets its requirements, check the acceptance criteria in [spec.md](./spec.md). Record results in [docs/TESTING.md](./docs/TESTING.md).
