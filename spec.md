# Specification

The imported prototype does not yet implement all planned behavior. See [current prototype differences](./design.md#current-prototype-differences).

**Owns:** what the app should do and what counts as success.
**Does not own:** technologies, storage, or class names (see [design.md](./design.md)); tasks and schedule (see [plan.md](./plan.md)).

**Due:** M1 (initial draft of all sections) - M2 (complete) - Update whenever required behavior changes, before changing the code.

[Back to INDEX](./INDEX.md)

---

## 1. Project Idea

**Problem:** Beginner phone photographers often recognize that a photo looks weak but cannot identify whether lighting, composition, framing, camera angle, distance, or another factor is responsible. General tutorials are difficult to apply while the user is standing in front of a scene and preparing to take a photo.

**Solution:** CameraMate combines an Android camera interface with visual analysis. Before capture, it evaluates either one requested camera view in Manual mode or periodically sampled views in Live mode. It presents an overall 0-10 score, scores for lighting, composition, and framing, and one prioritized "Start here" action. Guidance distinguishes actions the user must perform, such as reframing or moving, from exposure or zoom changes the device can support. The app may apply only supported camera settings. As a secondary workflow, it can evaluate a captured or user-selected photo and explain how to improve a future shot.

**In scope:** By the final milestone, CameraMate will provide camera permission handling, a live preview, Manual and Live guidance modes, bounded analysis and cancellation, 0-10 scoring, lighting/composition/framing details, practical pre-shot guidance, supported one-click exposure or zoom changes, capture/save/retake behavior, selection of one existing photo through the system picker, post-shot scoring for future improvement, settings/help, privacy disclosure before first analysis, and recovery from camera or analysis failures.

**Out of scope:** CameraMate will not move or reframe the phone for the user, change unsupported device controls, guarantee a perfect photograph, provide a full photo editor or automatic retouching workflow, maintain a social network or cloud photo library, or target professional photography workflows. Post-shot scoring gives future-shot guidance. Optional confirmed enhancement creates separate edits and preserves the original.

## 2. Users

**Target users:** People who regularly take photos with an Android phone but have limited formal photography training. Primary examples are students taking portraits and social photos and travelers taking scenery or landmark photos, including situations with limited battery or unreliable network access.

| ID | User Story | Priority |
|----|------------|----------|
| US-01 | As a beginner photographer, I want to score the current camera view so that I know whether the shot is usable before I capture it. | Must have |
| US-02 | As a beginner photographer, I want one prioritized, plain-language action so that I know what to improve first. | Must have |
| US-03 | As a phone photographer, I want the app to separate physical movement from supported camera changes so that I understand what the app can and cannot adjust. | Must have |
| US-04 | As a phone photographer, I want to apply supported exposure or zoom settings and reset them so that I can act on guidance quickly without losing control. | Must have |
| US-05 | As a user composing a changing scene, I want optional Live guidance that I can pause or resume so that I can balance feedback with battery and data use. | Should have |
| US-06 | As a user, I want to capture, save, or retake a photo from the guidance workflow so that I can complete the shot without leaving CameraMate. | Must have |
| US-07 | As a user reviewing an existing photo, I want a score and future-shot guidance so that I can improve the next time I photograph a similar scene. | Should have |
| US-08 | As a privacy-conscious user, I want to know whether images leave my device or are stored before analysis so that I can make an informed choice. | Must have |
| US-09 | As a user with unavailable camera access or analysis, I want a clear recovery path so that I can continue taking or selecting photos without guidance. | Must have |
| US-10 | As a user who wants to show a place, I want guided capture of a full 360° spherical panorama so that it can later be viewed as a walk-in tour. | Should have |

## 3. Acceptance Criteria

Each criterion describes behavior visible to a tester without reading the implementation.

| ID | Behavior | Observable Result | User Story | Priority |
|----|----------|-------------------|------------|----------|
| AC-01 | Explain guidance and image handling before first analysis | On first use, the app explains Manual and Live guidance and states whether sampled images leave the device and whether they are stored. The user can enable guidance or open the camera without guidance. | US-08 | Must have |
| AC-02 | Recover from unavailable camera permission | If camera access is denied, the app explains the problem and offers device settings, the system photo picker, and a retry. The app does not show a broken preview. | US-09 | Must have |
| AC-03 | Display the camera and mode controls | With permission granted, the camera screen displays an active preview, Manual and Live controls, capture, photo selection, settings, the current zoom, and either the latest score or an unscored state. | US-01, US-05, US-06 | Must have |
| AC-04 | Score one requested camera view in Manual mode | Selecting **Score this view** analyzes one sampled frame while the preview remains available. The user can cancel or take a photo, and taking a photo cancels the pending score. | US-01 | Must have |
| AC-05 | Present a clear structured result | A completed analysis shows an overall 0-10 score, a plain-language band, separate lighting/composition/framing scores, and the lowest dimension as the single **Start here** priority. Score bands are 0-3 major issue, 4-6 needs improvement, 7-8 good and usable, and 9-10 strong. | US-01, US-02 | Must have |
| AC-06 | Separate physical and device-supported guidance | The result labels physical advice under **You move** and lists only supported exposure or zoom changes under **Camera can adjust**. Unsupported values are named instead of silently applied. | US-03 | Must have |
| AC-07 | Apply and reset supported camera settings | Selecting the apply action changes only supported exposure or zoom values, shows the values that were applied, and preserves the camera preview. Reset restores the app-controlled camera values. | US-04 | Must have |
| AC-08 | Provide controllable Live guidance | In Live mode, the app samples the active preview at a bounded interval of about three seconds, keeps only the latest relevant result, and lets the user pause and resume. Sampling stops when the user pauses or leaves the camera. | US-05 | Should have |
| AC-09 | Capture, save, and retake | Capturing opens an unsaved preview. **Save photo** stores the original in the Android gallery. **Retake** discards only an unsaved capture; after saving, retake keeps the saved copy. | US-06 | Must have |
| AC-10 | Evaluate one selected photo | The system photo picker exposes only the chosen image to CameraMate. The user can preview it, request a score, cancel back to the source image, or choose another photo. | US-07, US-08 | Should have |
| AC-11 | Explain post-shot feedback without editing | A photo result shows the overall and dimension scores, reasons, and concrete guidance for a future shot. The app offers view photo, choose another, and retake with guidance, but does not modify the photo. | US-07 | Should have |
| AC-12 | Recover from analysis failure | When analysis fails or returns an invalid result, the previous score is cleared, the original camera or image source remains available, and the user can retry, return, or continue without guidance. | US-09 | Must have |
| AC-13 | Switch modes without losing the camera workflow | Manual and Live are states of the same camera interface. Switching modes does not create a second capture workflow, and returning from settings restores the prior camera mode and state. | US-01, US-05 | Should have |

## 4. Quality Requirements

| ID | Requirement | How It Is Checked |
|----|-------------|-------------------|
| QR-01 | Camera and recovery behavior works on the team's available Android phones, including an Android 12 device. | Repeat camera permission, preview, capture/save, and recovery checks on the iQOO Z1, OnePlus 13R, and Samsung S24 Ultra when available. |
| QR-02 | Leaving or pausing Live mode stops new analysis work so the app does not continue consuming camera, battery, network, or model resources in the background. | Observe requests or inference events while pausing, navigating away, and returning; confirm no new samples are processed while inactive. |
| QR-03 | Interactive controls have readable labels and expose useful accessibility descriptions. | Navigate each screen with TalkBack and verify that actions, score values, modes, and status messages are announced meaningfully. |
| QR-04 | A camera or model failure never traps the user or destroys the source image. | Force permission denial, cancellation, invalid model output, and unavailable analysis; confirm the documented retry, return, picker, or camera-only actions remain available. |

## 5. Open Questions

- ~~Which analysis route will ship?~~ Decided 2026-10-31 (T-09): the team's own FrameSense model, run on the phone. See [design.md](./design.md#analysis-service-decision).
- ~~Do sampled images leave the phone?~~ Not for scoring: frames are scored on the device and not stored. The exact first-use (AC-01) wording is still open; AI Compose remains a separate, confirmed cloud upload.
- Does the on-device model meet acceptable latency and quality on the available phones? On the API 36 emulator, a score takes about 1-2 s after the model is loaded; the three test phones are not yet measured. The baseline model's ranking quality is weak and needs retraining before results are presented as reliable.
- Which Android camera library and which exposure/zoom controls are supported consistently across the three available test phones?
- What final weights combine lighting, composition, and framing into the overall score, and what calibration dataset or review process will determine them? The current equal weights and the thresholds in `ShotScoring` are provisional.
- What measured latency, battery-use, and network-use thresholds will define acceptable Manual and Live performance?
- Should guidance preferences persist across launches, and if so, which settings are stored locally?

## AC-14 · Optional photo enhancement (T-15)

After capture or import, Enhance photo confirms a cloud upload before requesting exactly Natural, Vivid and Cinematic parameter plans. Each satisfies its style-specific shared bounds; camera settings are excluded. Local previews must differ visibly from the original and each other without excessive additional highlight/shadow clipping. One repair is allowed for invalid results; network/authentication failures and cancellation do not repair. Failure preserves the original and offers retry.

Comparison occupies the existing photo viewport: original fixed on the left, three vertically scrollable styles on the right. All four images expand within that viewport; tapping again or × returns with scroll position preserved. Expansion selects the version for the existing Save action, including the original, with independent saved states. Take another returns to camera. No UI changes before Enhance photo. Rotation restores selection/results after file checks; cancel, exit and source replacement discard stale responses.

## AC-15 · Guided spherical panorama capture (T-18)

Supports US-10. Capture only; [AC-16](#ac-16--stitch-a-360-photo-on-the-phone-t-18) stitches the set, and the interactive walk-in viewer is a later task.

- From the camera controls panel, **360°** opens a separate capture screen. Leaving it returns to a working camera preview.
- Before Start, the screen explains how to stand and turn. Start is accepted only with the camera aimed near the horizon. It then locks exposure and white balance where the camera supports it, and says so when it cannot.
- Each planned shot appears as a dot in the viewfinder at its real direction. The next dot is highlighted, and an edge arrow points to it when it is out of view. The plan covers the whole sphere, including straight up and straight down, with overlapping frames; the widest zoom the phone offers keeps the count low.
- A shot is taken automatically, with haptic feedback, only when the centre ring rests on the next dot, the phone is upright (except for the straight-up and straight-down shots) and it is held steady. The counter shows shots taken out of the total.
- **Undo** removes the most recent shot. **Finish** becomes available when every shot is taken.
- Shots and a `capture.json` pose record are saved only in app-private storage; nothing is uploaded or added to the gallery. After Finish, the user may share the set as a ZIP through the system share sheet.
- Leaving before the set is complete asks whether to keep shooting, discard the shots, or keep them and leave.
- Without camera permission or a rotation sensor, the screen explains why capture is unavailable instead of showing broken guidance.

## AC-16 · Stitch a 360° photo on the phone (T-18)

Supports US-10. Turns one complete AC-15 shot set into a single spherical photo. The interactive walk-in viewer is a later task.

- After Finish, **Make 360° photo** stitches the set on the phone. Nothing is uploaded, and the shots and `capture.json` stay unchanged.
- Stitching shows its progress and can be cancelled. Cancelling, or leaving the screen, discards the partial result and keeps the shots, so the user can try again.
- The result is a 2:1 equirectangular JPEG of 4096 × 2048 pixels that covers the full sphere, including straight up and straight down.
- Alignment starts from each shot's recorded pose and is corrected from the picture content where shots overlap, so edges and straight lines continue across seams. Where an overlap has too little detail to match, such as a plain ceiling or clear sky, the recorded pose is used instead of failing. If the camera's reported field of view is wrong, it is corrected from the overlaps too.
- Brightness differences between shots are evened out, and seams are blended, so a set taken as AC-15 describes shows no hard edges or visible exposure steps.
- (T-19) Seams run where overlapping shots agree, such as floor, wall or sky, and avoid cutting through objects that look different in two shots, such as nearby furniture seen with parallax. An object then comes from one shot, whole, instead of being split.
- (T-19) Brightness is evened out over a wide band either side of each seam, so no hard brightness step is visible at a seam.
- (T-19) A shot whose overlaps have too little detail to match follows the corrections of its matched neighbours instead of keeping its raw sensor pose.
- The finished photo is shown as a flat preview. **Save to Photos** stores it in the gallery with Photo Sphere (GPano) metadata, so gallery apps that support 360° photos open it as one. **Share** hands it to the system share sheet. Saving and sharing are explicit actions, as in AC-09.
- An incomplete set cannot be stitched; the screen says so instead of producing a photo with holes. Any part of the sphere no shot covers is filled with neutral grey.
- If stitching fails, for example because a shot cannot be read or the phone runs out of memory, the app explains the problem, keeps the shots and offers to try again.
- Target, provisional until measured on the team's phones: a 29-shot set stitches in under 60 seconds.

## AC-17 · Look around a 360° photo in the app (T-20)

Supports US-10. Shows a photo stitched under AC-16 as a sphere the user stands inside.

- On the stitched result page, **View in 360°** opens the photo in a full-screen viewer, facing the direction the user faced at Start.
- Dragging with one finger turns the view; the picture follows the finger. Looking straight up and straight down is possible, but the view never flips over. Pinching zooms between a wide and a close view; double-tapping returns to the start direction and zoom.
- **Move phone** switches to motion mode: turning the phone turns the view, as if looking through it into the room. The view does not jump when motion mode starts, and dragging still turns it sideways. **Use touch** switches back.
- The viewer reads only the stitched photo in app-private storage; nothing is uploaded. If the photo cannot be read, the viewer says so and returns, instead of showing a blank screen.
- Without a rotation sensor, motion mode is not offered.
- On the 360° screen, before Start, **Open 360° photo** opens the system photo picker, so only the chosen photo is shared with the app. A photo twice as wide as it is tall (an equirectangular 360° photo, such as one saved with Save to Photos or taken by another 360° camera) is copied into app-private storage, replacing the previous copy, and opened in the viewer. Any other photo is refused with a short explanation.
