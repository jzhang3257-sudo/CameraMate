# Design

This document describes the imported camera prototype and its relationship to the planned course app. See [specification](../spec.md) for final acceptance criteria and [plan](../plan.md) for active work.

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

The course logo source remains in `docs/assets/icon`. Its integration into the imported launcher resources must be reported separately from the existence of the design asset. Third-party notices and license files remain with the code.

## Verification status

Historical prototype testing includes OnePlus 13R. This migration has not been rebuilt or retested. Other devices and the complete course specification are not claimed as verified.
