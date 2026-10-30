# Testing

## Cloud Compose restoration — verification pending

- The app manifest removes the Internet permission and the build no longer configures a service URL or demo API key. `LocalOnlyPrivacyTest` checks the installed app's requested permissions and that the historical remote client is absent from its runtime classpath.
- On 2026-10-30, source checks confirmed the manifest removal marker, disconnected production remote client, private-first capture, and absence of remote build configuration. These checks do not verify the merged manifest or runtime behavior.
- A CLI attempt to build and run unit checks stopped before compilation because Gradle could not establish a loopback connection. The earlier successful Room build predates the local-only changes.
- Rebuild and install the updated app. Verify that Compose asks for confirmation, cancel sends nothing, and a configured service can analyze a preview. Capture stays in private storage until **Save to Photos**; sample scores remain local and enhancement is unavailable.
- A user-selected gallery photo or a photo explicitly saved to Photos may be handled by a separate gallery or backup application according to the device's settings.

## T-05 migration status

No fresh build, automated tests or device checks were performed for this migration. Historical prototype verification is recorded in [code/README.md](../code/README.md#validation-and-limits); it does not establish that the migrated branch passes. The template examples below are not actual test results.

## T-06 UI checks — 2026-10-27

Checked on the Medium Phone API 36 emulator with JDK 21. The debug build and installation succeeded in Android Studio.

- Mock AC-05 presentation: randomized scores render in the translucent card; Details expands and collapses. No real analysis was verified.
- AC-03 presentation subset: only one live-camera action button is visible per page; left/right swipes work and generating a score preserves its action page. The filled preview has no letterbox bars, camera controls use a translucent gradient, and status fits on one line with full details available by tapping it. Near-top tap focus reported `focused`.
- AC-09 regression subset: capture saved an image using the viewfinder aspect ratio, and Take another returned to the live preview. This does not verify the complete AC-09 save/retake specification.
- Camera-mode demonstration: Manual/Live controls appear before capture. Manual generates one sample score when requested. Live updates randomized sample scores about every three seconds; Pause retained all four displayed values across a wait longer than two update intervals, and Resume generated a fresh result. These are UI demonstrations, not real inference or completed AC-08 coverage.
- Source navigation: capturing from Live opens Original with Live camera available separately from the guidance modes. A requested photo score stayed unchanged across a Live update interval. Returning through Live camera restored the selected Live mode; switching to Manual cleared the camera score and enabled Score this view. Photo operations remain separate swipe pages, and the enhancement page displays its AI upload notice. Enhanced-image comparison was not exercised.

## T-07 package organization — 2026-10-29

- Android Studio `:app:assembleDebug`: **Pass** on Medium Phone API 36 / configured JDK. The build reported one Kotlin warning at `ui/camera/ViewfinderOverlay.kt:52`.
- Install/run action: installation completed successfully on the Medium Phone API 36 target. The camera and photo interaction flows were not manually rechecked after the package move.
- No unit or instrumentation tests were run for T-07.

**Owns:** how each acceptance criterion is verified, and the latest results.
**Does not own:** the criteria themselves (see [spec.md](../spec.md)) or test commands (see [README](../README.md#checks)).

**Due:** M3 (started) · M4 (complete)

[Back to INDEX](../INDEX.md)

---

## Acceptance Criteria Verification

Refer to criteria by ID; do not restate them here. Every must-have criterion needs at least one entry.

| AC | Method | Test Name or Manual Steps | Last Result | Date |
|----|--------|---------------------------|-------------|------|
| *AC-01 (example)* | *Unit* | *`AddTaskViewModelTest.savesTrimmedTitleOnce`* | *Pass* | *[date]* |
| *AC-03 (example)* | *Manual* | *Save two tasks, force-stop the app, enable airplane mode, relaunch; confirm both tasks appear.* | *Pass* | *[date]* |
| AC-[xx] | [Unit / UI / Manual] | [test name or steps] | [Pass / Fail] | [date] |

*Method:* Unit · UI (automated) · Manual. Name the test framework in each test entry or in [design.md](../design.md#5-tech-stack).

## Quality Requirements Verification

| QR | How It Was Checked | Last Result | Date |
|----|--------------------|-------------|------|
| QR-[xx] | [steps or tool] | [Pass / Fail] | [date] |

## Devices and Configurations Tested

- [e.g., Pixel 8 emulator, API 35, light and dark theme]
- [e.g., Physical device model, API level]

## Known Issues

[Link to open GitLab issues labeled `bug`, or list them briefly with their AC IDs.]
