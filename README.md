<img src="./docs/assets/icon/icon.png" alt="CameraMate icon" width="96">

# CameraMate

CameraMate is an Android photography assistant that helps beginners improve their photos with scores and practical guidance for lighting, composition, and framing.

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
| Development tools | Android Studio 2026.1.4 |
| Language and SDK | Kotlin 2.2.10 with Android SDK and Jetpack Compose |
| Target platform | Android 10 (API 29) or higher, emulator or physical device |

1. Clone this repository, using the **Clone** button on its GitLab page to copy the URL: `git clone https://git.doit.wisc.edu/cdis/cs/courses/cs407/fa2026/teams/T_30/T_30-project.git`
2. Open the `code/` folder (not the repository root) in Android Studio.
3. No API key or other local configuration is currently required. Never commit API keys.
4. Select an emulator or connected Android device and click **Run** for the `app` configuration.

## Checks

Run these commands from the `code/` folder. List only the commands your team has agreed on and confirmed work.

| Check | Command |
|-------|---------|
| Build | `.\gradlew.bat assembleDebug` |
| Unit tests | `.\gradlew.bat test` |
| UI tests | `.\gradlew.bat connectedDebugAndroidTest` |
| Lint | `.\gradlew.bat lint` |

To confirm the app meets its requirements, check the acceptance criteria in [spec.md](./spec.md). Record results in [docs/TESTING.md](./docs/TESTING.md).
