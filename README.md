<img src="./docs/assets/icon/icon.png" alt="CameraMate icon" width="96">

# CameraMate

CameraMate is an Android photography assistant that helps beginners improve their photos with scores and practical guidance for lighting, composition, and framing.

The current branch demonstrates Manual/Live scoring with local randomized sample values. Real image scoring is not connected yet; the existing AI Compose and photo-enhancement features use a separate external service.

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

1. Clone this repository, using the **Clone** button on its GitLab page to copy the URL: `git clone https://git.doit.wisc.edu/cdis/cs/courses/cs407/fa2026/teams/T_30/T_30-project.git`
2. Open the `code/` folder (not the repository root) in Android Studio, configure the Android SDK, and select JDK 21 as the Gradle JDK before syncing.
3. Camera controls and sample scoring work without an API key. For AI Compose or photo enhancement, set `OPENROUTER_API_KEY` locally or configure the ignored `code/backend/.env` using `code/backend/.env.example`. Never commit API keys. See [code/README.md](./code/README.md) for AI setup details.
4. Select an emulator or connected Android device and click **Run** for the `app` configuration.

## Checks

Run these checks from the `code/` folder with a compatible Gradle JDK. This branch has passed the debug build and the emulator checks recorded in [docs/TESTING.md](./docs/TESTING.md); the automated test and lint commands below have not been rerun for T-06.

| Check | Command |
|-------|---------|
| Build | `.\gradlew.bat assembleDebug` |
| Unit tests | `.\gradlew.bat testDebugUnitTest` |
| UI tests | `.\gradlew.bat connectedDebugAndroidTest` |
| Lint | `.\gradlew.bat lintDebug` |

To confirm the app meets its requirements, check the acceptance criteria in [spec.md](./spec.md). Record results in [docs/TESTING.md](./docs/TESTING.md).
