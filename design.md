# Design

**Owns:** how the UI, state, and storage work together to meet the acceptance criteria in [spec.md](./spec.md).
**Does not own:** required behavior (see [spec.md](./spec.md)); tasks and schedule (see [plan.md](./plan.md)).

**Due:** M2 · Update whenever the structure of the app changes.

[Back to INDEX](./INDEX.md)

---

## 1. Architecture Overview

The following diagram preserves the planned course architecture from T-04. T-05 imports a working camera prototype using native Android Views, CameraX and external AI calls; it does not implement the planned scoring or Manual/Live guidance system. The planned Compose architecture below is not a description of the imported implementation. See Current architecture and Current prototype differences below for the actual code and remaining gaps.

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

The table above describes the approved wireframe target, not a claim that all screens are implemented. The imported prototype provides camera preview, capture, photo selection and enhancement with a different flow; the scoring screens and Manual/Live guidance remain unimplemented.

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

In the planned workflow, settings returns to the camera state and mode from which it was opened. Capture cancels an in-flight manual score. Pausing Live or leaving the camera stops analysis. Permission and analysis failures preserve a path back to the camera or source photo.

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
| `MainActivity` and `SessionModel` (imported prototype) | Preview readiness, active operation, camera controls, source photo, enhancement result and retained choices | Capture, AI Compose, enhance, cancel, reset, import and export |
| Planned camera screen state holder (not implemented) | Permission, preview readiness, Manual/Live mode, score, analysis status, supported camera values, and current photo source | Score, cancel, capture, switch mode, pause/resume, apply/reset, choose photo |
| Planned analysis coordinator (not implemented) | Loading, validated scoring result, cancellation, or recoverable error | Score current view/photo, start/stop Live sampling, cancel or retry analysis |

## 4. Storage and Data

**Data model:**

| Entity | Key Fields | Source | Stored In |
|--------|------------|--------|-----------|
| Scoring result (planned) | Overall score, Lighting/Composition/Framing scores, reasons, Start here action, optional supported camera changes | External API or team-model adapter using one shared contract | In-memory UI state; no score history is implemented or specified |
| Image source (planned) | Camera frame or selected photo URI; captured original and save state | Camera preview, Android system photo picker, or capture action | Selected source held for the active workflow; captured original saved to gallery only after Save |
| Camera settings (planned) | Supported zoom and exposure values and device-confirmed result | Current Android camera | In-memory camera state; no preference persistence is implemented |

Planned course requirements: before the first analysis, disclose whether the image leaves the device and whether a service retains it. Exact wording depends on the selected scoring route. Do not automatically upload a photo merely because the camera or picker is opened. Post-shot feedback advises how to improve a future shot; it does not edit the selected image.

**External APIs:**

| API | Purpose | Notes |
|-----|---------|-------|
| External visual AI API adapter (planned) | Score a sampled camera view or user-selected photo | Final scoring route and cost limits remain undecided; the prototype uses OpenRouter for composition and enhancement, not scoring |
| Team-model adapter (planned) | Provide the same scoring result using the team's model | Feasibility and local-vs-remote deployment are undecided; no model integration is in the current code |

## 5. Tech Stack

The table below describes the imported implementation. The wireframe scoring architecture above remains a planned target. Setup requirements are listed in the [README](./README.md#setup).

| Purpose | Technology |
|---------|------------|
| UI | Kotlin and native Android Views; no Compose UI in the imported prototype |
| Navigation | Activity-coordinated camera and photo workflows; S01-S12 remain target wireframe states |
| State | AndroidX ViewModel, lifecycle-aware coroutines and retained SessionModel state |
| Local storage | App-private working files and Android media storage for exports |
| Networking | OkHttp, OpenRouter/Gemini 2.5 Flash for composition and enhancement; optional Python backend |
| Camera and build | CameraX; minSdk 29, compile/target SDK 36, JDK 17 |

## 6. Design Decisions

These are planned course product decisions retained from T-04. Some differ from the imported prototype; the explicit gap table below records those differences without silently changing the specification.

| Decision | Alternatives Considered | Reason |
|----------|-------------------------|--------|
| Manual and Live are modes of one camera interface | Separate screens or separate capture flows | Keep capture behavior consistent; Live can pause/resume without leaving the camera |
| Show Lighting, Composition, and Framing scores with one Start here action | Present several equally prominent recommendations | User feedback said several suggestions compete for attention; prioritize one actionable improvement |
| Separate You move advice from Camera can adjust settings | Let the app imply it can solve all composition problems | Physical movement is performed by the user; the app applies only supported exposure or zoom values |
| Use one scoring result contract for external API and team-model adapters | Couple the UI to one provider | The project has not selected a route; a shared result keeps the UI independent while feasibility is tested |
| Use the system photo picker and save captures only after explicit Save | Broad photo-library access or automatic upload/save | Expose only a selected image and preserve user control over image handling |
| Keep post-shot evaluation as future-shot guidance, not photo editing | Add an automatic retouching workflow | Matches the project specification and keeps pre-shot guidance as the primary feature |
| Overall score aggregation and model route | Rounded mean, calibrated weights; external API or team model | The PDF shows a rounded-mean example, but scoring weights, calibration, route, and deployment remain open decisions |


## Imported prototype implementation (T-05)

## Current architecture

The Android prototype uses Kotlin, native Android Views, CameraX and lifecycle-aware coroutines. It does not use the course starter's Jetpack Compose UI.

`MainActivity` coordinates user actions; `SessionModel` retains working state. `CameraSession` binds the camera and applies supported controls. `CameraScreen`, `CameraControls` and `ViewfinderOverlay` render preview and controls.

AI Compose samples the preview, sends a compressed image and device capabilities through `EnhancementClient`, validates a `ComposePlan`, and applies zoom, mapped subject focus and EV. Requests can be cancelled, and stale results are rejected. The app cannot physically move the phone or guarantee optical lens switching.

Photo import and enhancement use `PhotoImport`, `ImagePipeline` and `PhotoStorage`. Originals are preserved; users can compare and export results. Working files remain in app-private storage; exported photos use Android media storage.

## Analysis service decision

For the classroom debug demo, the phone calls OpenRouter over HTTPS using `google/gemini-2.5-flash`. This avoids dependence on a laptop-hosted server. A credential is injected from local configuration during the build and is recoverable from the resulting demo APK; this is a classroom configuration, not a production credential design.

Images submitted for analysis leave the phone. Provider-side retention has not been independently verified and must not be described as zero retention. The final first-use privacy disclosure remains outstanding.

An optional Python backend, JSON schemas and contract tests are included. Release builds omit the embedded demo credential and use a configured HTTPS backend. No public backend deployment is claimed. The current prototype uses an external model; a custom model remains a possible future alternative, not an implemented component.

## Current prototype differences

| Planned course behavior | Imported prototype |
|---|---|
| Overall and dimension scores | Not implemented; development deferred |
| Manual/Live scoring guidance | Not implemented |
| Separate apply action after guidance | AI Compose automatically applies supported changes |
| Unsaved capture preview before saving | Capture saves the original |
| Post-shot advice without editing | Prototype includes optional photo enhancement |
| First-use analysis privacy explanation | Not yet completed to the specified acceptance criterion |

The specification remains the planned target. Importing the prototype does not mark these criteria complete or silently revise the final scope. Product decisions and follow-up tasks must resolve the differences.

## Build and assets

The imported engineering baseline retains `edu.wisc.cameramate`, minSdk 29, SDK 36, JDK 17 and the matching Gradle configuration. The starter used a different package and build configuration; the two configurations should not be combined.

The course logo source remains in `docs/assets/icon`. T-05 retains the course launcher resources and references them in the imported manifest; launcher rendering has not been retested. Third-party notices and license files remain with the code.

## Verification status

Historical prototype testing includes OnePlus 13R. This migration has not been rebuilt or retested. Other devices and the complete course specification are not claimed as verified.
