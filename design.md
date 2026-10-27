# Design

**Owns:** how the UI, state, and storage work together to meet the acceptance criteria in [spec.md](./spec.md).
**Does not own:** required behavior (see [spec.md](./spec.md)); tasks and schedule (see [plan.md](./plan.md)).

**Due:** M2 · Update whenever the structure of the app changes.

[Back to INDEX](./INDEX.md)

---

## 1. Architecture Overview

Current code status: code/app contains the starter MainActivity Compose Scaffold and Greeting, plus the app theme. Camera preview, app navigation, scoring, a ViewModel, network/model adapters, and photo persistence are not implemented. The diagram shows the planned boundaries; the screen and model components are not present in code yet.

```mermaid
flowchart LR
    UI[Compose screens] -->|user events| VM[Planned screen state holder]
    VM -->|UI state| UI
    VM --> CAM[Planned camera adapter]
    CAM --> HW[Android camera APIs]
    VM --> FLOW[Planned analysis coordinator]
    FLOW --> CONTRACT[Shared scoring result contract]
    CONTRACT --> VM
    FLOW --> API[External visual API adapter - undecided]
    FLOW --> MODEL[Team model adapter - undecided]
    VM --> PICKER[Android system photo picker]
    VM --> PHOTO[Photo repository]
    PHOTO --> MEDIA[Android MediaStore]
```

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

All screens above are wireframes; none are implemented in the current code.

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
```

Settings returns to the camera state and mode from which it was opened. Capture cancels an in-flight manual score. Pausing Live or leaving the camera stops analysis. Permission and analysis failures preserve a path back to the camera or source photo.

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
| `MainActivity` (implemented starter) | Compose theme and sample Greeting only | Android activity creation and `setContent`; no project workflow events yet |
| Planned camera screen state holder (not implemented) | Permission, preview readiness, Manual/Live mode, score, analysis status, supported camera values, and current photo source | Score, cancel, capture, switch mode, pause/resume, apply/reset, choose photo |
| Planned analysis coordinator (not implemented) | Loading, validated scoring result, cancellation, or recoverable error | Score current view/photo, start/stop Live sampling, cancel or retry analysis |

## 4. Storage and Data

**Data model:**

| Entity | Key Fields | Source | Stored In |
|--------|------------|--------|-----------|
| Scoring result (planned) | Overall score, Lighting/Composition/Framing scores, reasons, Start here action, optional supported camera changes | External API or team-model adapter using one shared contract | In-memory UI state; no score history is implemented or specified |
| Image source (planned) | Camera frame or selected photo URI; captured original and save state | Camera preview, Android system photo picker, or capture action | Selected source held for the active workflow; captured original saved to gallery only after Save |
| Camera settings (planned) | Supported zoom and exposure values and device-confirmed result | Current Android camera | In-memory camera state; no preference persistence is implemented |

Before the first analysis, disclose whether the image leaves the device and whether a service retains it. Exact wording depends on the selected scoring route. Do not automatically upload a photo merely because the camera or picker is opened. Post-shot feedback advises how to improve a future shot; it does not edit the selected image.

**External APIs:**

| API | Purpose | Notes |
|-----|---------|-------|
| External visual AI API adapter (planned) | Score a sampled camera view or user-selected photo | Route, endpoint, authentication, cost limits, and image-retention behavior are undecided; no API configuration is in the current code |
| Team-model adapter (planned) | Provide the same scoring result using the team's model | Feasibility and local-vs-remote deployment are undecided; no model integration is in the current code |

## 5. Tech Stack

Libraries and frameworks the app uses. Development tools, language, and SDK versions are listed in the [README](./README.md#setup).

| Purpose | Technology |
|---------|------------|
| UI | Kotlin 2.2.10, Jetpack Compose, Material 3 |
| Navigation | No navigation library or project routes implemented; S01-S12 are wireframe states |
| State | AndroidX Activity Compose and Lifecycle Runtime KTX are present; project ViewModel/state holder not implemented |
| Local storage | No app data store implemented; planned capture saving uses Android MediaStore |
| Networking | No networking library or scoring endpoint implemented |
| Other SDKs | Android SDK (minSdk 29, compile SDK 37); camera library not selected or added |

## 6. Design Decisions

Record significant choices so teammates and reviewers understand why the app is built this way.

| Decision | Alternatives Considered | Reason |
|----------|-------------------------|--------|
| Manual and Live are modes of one camera interface | Separate screens or separate capture flows | Keep capture behavior consistent; Live can pause/resume without leaving the camera |
| Show Lighting, Composition, and Framing scores with one Start here action | Present several equally prominent recommendations | User feedback said several suggestions compete for attention; prioritize one actionable improvement |
| Separate You move advice from Camera can adjust settings | Let the app imply it can solve all composition problems | Physical movement is performed by the user; the app applies only supported exposure or zoom values |
| Use one scoring result contract for external API and team-model adapters | Couple the UI to one provider | The project has not selected a route; a shared result keeps the UI independent while feasibility is tested |
| Use the system photo picker and save captures only after explicit Save | Broad photo-library access or automatic upload/save | Expose only a selected image and preserve user control over image handling |
| Keep post-shot evaluation as future-shot guidance, not photo editing | Add an automatic retouching workflow | Matches the project specification and keeps pre-shot guidance as the primary feature |
| Overall score aggregation and model route | Rounded mean, calibrated weights; external API or team model | The PDF shows a rounded-mean example, but scoring weights, calibration, route, and deployment remain open decisions |
