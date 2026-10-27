# Changelog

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
