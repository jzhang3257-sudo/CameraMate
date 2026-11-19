# Changelog

## Unreleased — merged into `main` since Version 0.1

Newest first. Task details are in [plan.md](../plan.md) and test results in [docs/TESTING.md](../docs/TESTING.md).

- **T-23 (plan19's T-22, branch `feature/T-23-ai-beautify`):** AI Beautify now asks OpenRouter/Gemini for a strict region plan (face/smoothing/protect polygons, blemish boxes, per-region strength/feather/texture and global lip/eye/blush/shaping) after an explicit upload confirmation. The phone rasterizes the polygons with its skin mask and renders a detail-preserving guided-filter/LUT/makeup result; the original and edit stay local. An On-device only option keeps the GPUPixel/CPU fallback and uploads nothing. JSON contracts, client, region renderer and 127 tests are in place; a live OpenRouter plan on the arm64 emulator produced Balanced/Strong previews (skinDifference 11.5/16.25, variance 0.83/0.80, background ~0.7) and a 2.5 s 2048 save. The real phone (CPH2647) then ran the same live flow and saved a 1268 × 2048 result (Balanced 11.7/variance 0.82, Strong 16.46/0.77, save 6.7 s).

- **T-21 (!23, 2026-11-18):** 360° sets blended with OpenCV on the phone (colour gains per shot, graph-cut seams, multi-band blending), a dark result brightened, and every 360° shot exposed automatically as in the normal camera.
- **T-20 (!20, 2026-11-17):** in-app 360° viewer (View in 360°, Open 360° photo, drag, pinch, double tap, Move phone); the photo picker opens once on repeated taps.
- **T-19 (!19, 2026-11-17):** 360° seams chosen by graph cuts so objects stay whole, wider brightness blend, and plain shots follow their matched neighbours.
- **T-18 (!18, 2026-11-16):** guided 360° capture and on-phone stitching into a 4096 × 2048 Photo Sphere JPEG.
- **T-17 (!17, 2026-11-16):** live preview after full-screen pages, camera restart after reopening, and Back closes panels and pages first.
- **T-15 (!16, 2026-11-09):** confirmed three-style photo enhancement (Natural, Vivid, Cinematic) with comparison and save.
- **T-16 (!15, 2026-11-09):** explanation of photo handling before the first analysis.
- **T-13 (!14, 2026-10-31):** score card, dimension details and shooting guidance UI.
- **T-12 (!13, 2026-10-31):** ViewModel state for photo scoring.
- **T-09 to T-11 (!12, 2026-10-31):** on-device FrameSense scoring and the one-tap Fix it / Undo fix.
- **T-08 (!11, 2026-10-31):** local score history database.
- **T-07 (!10, 2026-10-29):** camera UI and supporting code organized into packages.
- **T-06 (!9, 2026-10-27):** Manual/Live sample-scoring modes and camera UI updates.
- **T-05 (!6, 2026-10-27):** camera prototype imported into the course repository.

## Version 0.1 — 2026-10-19

First shared GitHub milestone, collecting the current Android demo (package version 0.4).

### Camera
- CameraX live preview and still capture with original-photo export.
- Front/rear switching, supported flash modes, grid, tap autofocus and metering.
- Capability-based zoom presets and pinch zoom; EV step controls and camera reset.
- Lifecycle-aware binding, cancellation, device-result feedback and stale-request rejection.

### AI before capture
- Analyze the current preview with Gemini 2.5 Flash through OpenRouter.
- Parse a strict composition plan containing zoom ratio, EV, subject position and advice.
- Apply changes automatically, remapping the subject after zoom before AF/AE metering.
- Respect device limits and exposure quantization; report unconfirmed controls honestly.

### Photo editing
- Import existing photos; apply saturation, contrast, brightness and warmth independently of camera settings.
- Preserve originals and previous successful edits on failure/cancellation.
- Original/enhanced comparison, selected-version export and recent-photo recovery.
- Bounded image decoding, orientation handling and a 2048-pixel edited-image long-edge limit.

### Networking and validation
- Standalone HTTPS direct-provider mode for classroom demos; no computer or USB dependency.
- Build-time local credential injection without committing secrets.
- Optional manufacturer-backend mode and release builds without embedded demo credentials.
- Strict JSON/schema validation, response-size bounds, cancellation and no automatic paid-request retries.
- 42 Kotlin unit tests plus backend contract tests; lint, ktlint and detekt checks.

### Documentation
- Updated setup, feature list, architecture and verified device limitations.
- Apache-2.0 reference notices; private discussion records are excluded from this course import.
- Comment cleanup retaining technical caveats and license attribution.

### Verification
- OnePlus 13R: direct AI composition confirmed 1.5x, +0.6667 EV and subject focus with local servers stopped.
- Other phone models and a separate direct-provider photo-enhancement device run remain unverified.
