# CameraMate

CameraMate is an Android photography assistant for beginner photographers. The course specification describes the planned scoring and guidance experience. The imported prototype provides camera controls, AI-assisted composition, and photo enhancement; scoring is not implemented yet.

## Team

| Name | Wisc Email |
|---|---|
| Bowen Zheng | bzheng79@wisc.edu |
| Chunyu Song | csong222@wisc.edu |
| Jingqi Xu | jxu744@wisc.edu |
| Junkai Zhang | jzhang3257@wisc.edu |

See [INDEX](INDEX.md), [roles](docs/ROLES.md), [plan](plan.md), and [design](docs/design.md).

## Current prototype

- Camera preview, front/rear switching, capture, flash, grid, tap focus, zoom and EV controls.
- AI Compose analyzes a preview frame and automatically applies supported zoom, subject focus and exposure compensation.
- Existing-photo import, brightness/saturation/contrast/warmth enhancement, comparison and export.
- Scoring, the planned Manual/Live guidance modes and full course acceptance coverage remain unfinished.

See the design document for differences between the prototype and the final specification.

## Setup

Open `code/` in Android Studio. The imported project uses JDK 17, Android SDK 36 and its included Gradle wrapper. The minimum Android version is Android 10 (API 29).

For the standalone debug demo, provide `OPENROUTER_API_KEY` in the local environment or copy `code/backend/.env.example` to the ignored `code/backend/.env` and configure it locally. Do not commit credentials. AI requires internet access and valid provider credentials; camera-only use does not require an AI connection.

Run the `app` debug configuration. The demo calls OpenRouter using Gemini 2.5 Flash directly from the phone; it does not require the computer to remain connected. Release builds omit the demo key and require an optional backend configuration. See [prototype setup](code/README.md) and [backend documentation](code/backend/README.md).

## Checks

From `code/`, the imported project provides:

```powershell
./build.ps1 -JavaHome C:/path/to/jdk17 assembleDebug testDebugUnitTest lintDebug detekt ktlintCheck
python -m unittest discover -s backend -v
```

These are verification commands, not a claim that the migration has passed them. No new migration build or device test has been performed. Historical prototype checks and limitations are documented in `code/README.md`; current course verification belongs in `docs/TESTING.md`.

## Attribution

The prototype was developed with AI assistance, including OpenAI Codex. Inline citations identify assisted code. Preserve the third-party notices and licenses under `code/`. This import is not a claim of independently authored, unassisted code.
