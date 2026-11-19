# Specification

**Owns:** what the app should do and what counts as success.
**Does not own:** technologies, storage, or class names (see [design.md](./design.md)); tasks and schedule (see [plan.md](./plan.md)).

**Due:** M1 (initial draft of all sections) - M2 (complete) - Update whenever required behavior changes, before changing the code.

[Back to INDEX](./INDEX.md)

---

The imported prototype does not yet implement all planned behavior. See [current prototype differences](./design.md#current-prototype-differences).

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
| AC-14 | Offer optional three-style photo enhancement | After capture or import, **Enhance photo** asks for confirmation before uploading a preview, then shows exactly Natural, Vivid and Cinematic versions next to the unchanged original; camera settings are never changed. Each version differs visibly from the original and from the others without much extra highlight or shadow clipping. An invalid result is repaired at most once; network or sign-in failures and cancellation are not repaired. On failure the original is kept and Retry is offered. The original stays fixed on the left and the three styles scroll on the right; tapping any image expands it within the same area, and tapping again or × returns with the scroll position kept. The expanded image is what **Save** stores, each version keeps its own saved state, and **Take another** returns to the camera. Nothing changes before Enhance photo is tapped. Rotation keeps the selection and results; cancelling, leaving or replacing the source discards late responses. | — (see Open Questions) | Not set (see Open Questions) |
| AC-15 | Guide capture of a full 360° shot set | **360°** in the camera controls opens a separate capture screen, and leaving it returns to a working camera preview. Before **Start** the screen explains how to stand and turn; Start is accepted only when the camera points near the horizon. Every shot is exposed and white-balanced automatically, as in the normal camera, whichever way the user faces at Start; stitching evens out the differences between shots. Every planned shot appears as a dot at its real direction, the next dot is highlighted, and an arrow at the edge points to it when it is out of view. The dots cover the whole sphere, including straight up and straight down, with overlapping frames, using the widest zoom the phone offers. A shot is taken automatically, with a vibration, only when the centre ring rests on the next dot, the phone is upright (not required straight up or down) and held steady; a counter shows shots taken out of the total. **Undo** removes the last shot, and **Finish** becomes available only when every shot is taken. Shots and their pose record stay on the phone, are not uploaded or added to the gallery, and can be shared as a ZIP after Finish. Leaving early asks whether to keep shooting, discard the shots, or keep them and leave. Without camera permission or a rotation sensor, the screen explains why capture is unavailable. | US-10 | Should have |
| AC-16 | Stitch a 360° photo on the phone | After Finish, **Make 360° photo** stitches the set on the phone; nothing is uploaded and the shots are unchanged. Progress is shown and stitching can be cancelled; cancelling or leaving discards the partial result and keeps the shots. The result is a 2:1 photo of 4096 × 2048 pixels covering the whole sphere, including straight up and straight down. Edges and straight lines continue across seams: shots are lined up by matching features found in each overlap, not by the recorded directions alone, which can be several degrees off; where an overlap is too plain to match (a white ceiling, clear sky) the recorded direction is used instead of failing, and a wrongly reported field of view is corrected. The stitching report lists, for every neighbouring pair, how well its matched features line up afterwards (provisional target: under 0.5° for three quarters of them). Seams run where neighbouring shots agree (floor, wall, sky), so an object that looks different in two shots, such as nearby furniture, comes from one shot whole instead of being cut. Brightness is evened out over a wide band either side of each seam, so there is no hard edge or exposure step, and a result that is too dark overall is brightened towards a normal exposure. A shot that cannot be matched follows its matched neighbours. The result is shown as a flat preview; **Save to Photos** stores it so that gallery apps supporting 360° photos open it as one, and **Share** opens the share sheet. An incomplete set cannot be stitched and the screen says so; any part no shot covers is neutral grey. On failure (unreadable shot, out of memory) the app explains, keeps the shots and offers to try again. Provisional target until measured on the team's phones: a 29-shot set in under 60 seconds. | US-10 | Should have |
| AC-17 | Look around a 360° photo in the app | **View in 360°** on the stitched result opens a full-screen sphere view facing the direction the user faced at Start. Dragging turns the view with the picture following the finger; looking straight up and down works without the view flipping over. Pinching zooms between a wide and a close view, and a double tap returns to the start direction and zoom. **Move phone** makes the view follow the phone's rotation, starting without a jump, while dragging still turns it sideways; **Use touch** switches back, and motion mode is not offered without a rotation sensor. Before Start on the 360° screen, **Open 360° photo** opens the system photo picker (only the chosen photo is shared); a photo twice as wide as it is tall opens in the viewer, and any other photo is refused with a short explanation. Nothing is uploaded; if a photo cannot be read, the viewer says so and returns instead of showing a blank screen. | US-10 | Should have |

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
- Which user story and priority does AC-14 (optional photo enhancement) serve? It was added with T-15 without a user story; US-07 asks for future-shot guidance, not edits.
