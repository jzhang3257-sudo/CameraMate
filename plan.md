# Plan

**Owns:** the current task and what comes next.
**Does not own:** required behavior (see [spec.md](./spec.md)); how the app is built (see [design.md](./design.md)).

**Only this file activates work.** A task may be started, by a teammate or an AI assistant, only when it appears under **Active Tasks**.

**Due:** M1 · Update whenever a task starts, finishes, or is blocked.

[Back to INDEX](./INDEX.md)

---

## Current Milestone

**M4**, due **2026-12-04** · Coordinator and Product Owner: see [docs/ROLES.md](./docs/ROLES.md)

**Goal:** Refine usability and reliability, validate supported phones, and prepare a reproducible final demonstration (AC-01 to AC-13, AC-18; QR-01 to QR-04).

## Active Tasks

Keep this list short. Each team member should have no more than one or two active tasks.

| ID | Task | Implements | Owner | Issue / Branch |
|----|------|------|-------|----------------|
| T-23 | AI Beautify (plan19's T-22): after confirmation, ask OpenRouter/Gemini for a strict region plan (smoothing/protect polygons, blemishes, strengths), render the plan locally with a detail-preserving guided filter and lip/eye/shaping, show a before/after preview with three strengths, save a separate 2048 px `_beautified` copy, and keep an On-device only fallback | AC-18, US-11 | Team | `feature/T-23-ai-beautify` |
| T-24 | Lock the phone camera layout to portrait, animate compact controls to the grip, frame and save 4:3 photos with modes and shutter below the viewfinder, add a switchable horizon level next to the grid control, and start the entire area outside the shot black and gradually reveal the live scene when the phone is steady in light | Camera capture and composition guidance | Team | `features/T-24-camera-orientation-and-horizon-level` |
| T-30 | Unify app screens with the black camera theme and improve spacing and navigation in AI Enhance and AI Beautify | Camera and photo editing UI | Team | `feature/T-30-camera-theme-and-ai-layout` |
| T-31 | Match captured selfies to the mirrored front-camera preview at all device rotations | Camera capture | Team | `feature/T-31-selfie-preview-mirroring` |
| T-26 | Test the full 360° walk-in flow on the team's phones and fix stitching and viewer problems found | AC-15 to AC-17, QR-01 | Junkai Zhang | — |
| T-27 | Make AI scoring give real, scene-specific advice and a Score → adjust → Score again loop: face checks (cut, in shadow, small) and phone tilt, advice built from the same result as the Better frame box, score change and a "take the shot" verdict, the box follows the phone and is drawn on scored photos; Live guidance is hidden | AC-05, AC-06, AC-11 | Chunyu Song | `feature/T-27-score-advice` |
| T-28 | Improve camera usability and reliability: walk every screen with TalkBack, force failure cases, check that retry/return always work, and fix the bugs found | AC-12, AC-13, QR-03, QR-04 | Bowen Zheng | — |
| T-29 | Finish AI Beautify (skin matrix, multiple faces, 12 MP save), update TESTING.md, and prepare the final demo flow | AC-18, QR-01, QR-02 | Jingqi Xu | — |
| T-33 | AI tips that explain a score: the user chooses Gemini in the cloud (OpenRouter, uploads the photo) or Gemma 4 E2B on the phone (LiteRT-LM, one-time 2.6 GB download verified by SHA-256); the model gets the score and Better frame box and only explains, tips that contradict the box are dropped, and the rule-based advice stays when AI is unavailable | AC-05, AC-06, AC-11 | Chunyu Song | `feature/T-33-ai-tips` |
| T-36 | Polish the whole app before the final demo: haptic and visual feedback in the composition guide, a clearer Better frame box, back navigation that never loses photos or edits, every button and setting connected to its function, and a pass over memory, storage cleanup and code | AC-05, AC-06, AC-12, AC-13, QR-03, QR-04 | Team | `feature/T-36-app-polish` |
| T-37 | Walk In: turn a room video from the camera into a 3D Gaussian splat model trained on the phone (Brush over Vulkan), keep scans in a library, and walk or orbit through them; Android 12+ with Vulkan | US-10 | Junkai Zhang | `feature/walk-in` |
| T-38 | Score again until the shot is right: the Score button always scores the current view again; with Cloud chosen, Gemini scores composition and framing and gives the Better frame box (weighted overall with a weakest-link cap); "Turn left / Tilt up" words join the T-35 guide, and after its zoom-in CameraMate scores the new view again | AC-05, AC-06, AC-07 | Chunyu Song | `feature/T-34-guide` |
| T-39 | Record video in CameraMate's own camera: a Photo/Video switch saves videos with sound to the gallery (Movies/CameraMate) with a timer and stop button, and Walk In's New scan records through the same camera in a scan mode with a fixed format (back main camera, 1080p, 30 fps, SDR, no sound, 1×), a warning when the phone turns too fast, a two-minute limit and the focal length saved beside the video, then imports the recording at the chosen quality | US-10, AC-03, AC-09, AC-13 | Junkai Zhang | `feature/T-39-video-recording` |
| T-40 | Walk In keeps training and the view sharp: the scene always renders at full size once it stops moving; training continues a stopped or paused scan from its last saved model and step, and Train more adds steps to a finished scan from its current model; the model is saved every 50 steps; leaving Walk In while a scan trains or a video is read keeps the work going in the background with a progress notification (a foreground service) where the phone allows it, and a scan whose process ended or was frozen mid-training carries on from its last saved model | US-10 | Junkai Zhang | `feature/T-40-walkin-resume-and-sharp-view` |

## Next

| ID | Task | Implements | Owner | Issue |
|----|------|------------|-------|-------|
| — | No queued task. | | | |

T-23 is code-complete on its branch and its JVM tests pass. The AI region-plan contract, client, region rasterizer and local guided-filter renderer are implemented and a **live OpenRouter plan** has run on an arm64 emulator: Balanced `skinDifference 11.5`/variance 0.83, Strong 16.25/0.80, background ~0.7, preview 0.4–0.7 s, 2048 save 2.5 s. The first schema was too complex for Gemini and the hair protect region caused a forehead line; both are fixed (simplified provider schema, strict local validation; hair protect ignored). The prior GPUPixel path remains only as the On-device only fallback. A real phone (CPH2647) then ran the live flow and saved a 1268 × 2048 result (Balanced 11.7/variance 0.82; Strong 16.46/0.77; save 6.7 s). Before **Done**, the team still needs the skin matrix (deep/medium/light under warm/cool/low light), glasses/multiple faces, a 12 MP portrait save, a backend `/v1/beautify-advice` endpoint, and a TalkBack walk-through.

Tasks here are queued and should be moved into Active Tasks as capacity opens, keeping each member to no more than one or two active tasks.

## Blocked

| ID | Blocked By | What Is Needed, From Whom |
|----|------------|---------------------------|
| [T-xx] | [reason] | [e.g., API key from Product Owner] |

## Milestones

Align these with the project deadlines on Canvas.

| Milestone | Due | Goal | Acceptance Criteria Targeted | Status |
|-----------|-----|------|------------------------------|--------|
| M1 | 2026-10-23 | Camera workflow and shared model interfaces | AC-02, AC-03, AC-09, AC-10; initial AC-05 result format | [ ] |
| M2 | 2026-11-06 | Manual scoring and supported one-click camera adjustment/reset | AC-04 to AC-07, AC-12 | [ ] |
| M3 | 2026-11-20 | Live guidance and secondary photo evaluation | AC-01, AC-08, AC-10 to AC-13 | [ ] |
| M4 | 2026-12-04 | Refine usability and reliability, validate supported phones, and prepare a reproducible final demonstration | AC-01 to AC-13, AC-18; QR-01 to QR-04 | [ ] |
| Final | Poster due 2026-12-09; demos 2026-12-08 to 2026-12-10 | Submit the final poster and demonstrate a polished CameraMate build with documented results and limitations | AC-01 to AC-13, AC-18; QR-01 to QR-04 | [ ] |

## Done

Move tasks here when their work is complete. Record the merge request when available. Record AI assistance for each task as required by the CS407 Use of Generative AI Policy; cite AI-assisted code in the code itself using the policy's required format.

| ID | Task | Completed | Merge Request | AI Assistance    |
|----|------|-----------|---------------|------------------|
| T-01 | Create initial Android app project | 2026-10-26 | !2 | No AI Assistance |
| T-02 | Complete README, specification, milestone roles, and team conventions | 2026-10-26 | !3 | No AI Assistance |
| T-03 | Add CameraMate app logo | 2026-10-26 | !4 | No AI Assistance |
| T-04 | Complete design documentation from the approved specification and wireframes | 2026-10-27 | !7 | OpenAI Codex |
| T-05 | Import camera prototype and document integration gaps | 2026-10-27 | !6 | OpenAI Codex |
| T-06 | Add Manual/Live sample-scoring modes and camera UI updates | 2026-10-27 | !9 | OpenAI Codex |
| T-07 | Organize camera UI and supporting code into clear packages; document package ownership | 2026-10-29 | !10 | OpenAI Codex |
| T-08 | Add local score history database | 2026-10-31 | !11 | OpenAI Codex |
| T-09 | Compare and prototype single-photo scoring options | 2026-10-31 | !12 | Anthropic Claude |
| T-10 | Define the photo scoring result format | 2026-10-31 | !12 | Anthropic Claude |
| T-11 | Connect one photo to the selected scoring model | 2026-10-31 | !12 | Anthropic Claude |
| T-12 | Add ViewModel state for photo scoring | 2026-10-31 | !13 | OpenAI Codex |
| T-13 | Display photo scores and shooting guidance | 2026-10-31 | !14 | OpenAI Codex, Anthropic Claude |
| T-15 | Route captured or selected photos to analysis and AI enhancement | 2026-11-09 | !16 | OpenAI Codex |
| T-16 | Explain photo handling before first analysis | 2026-11-09 | !15 | Anthropic Claude |
| T-17 | Fix camera preview and navigation bugs after the UI update | 2026-11-16 | !17 | Anthropic Claude |
| T-18 | Guided spherical panorama capture and on-phone stitching for 360° walk-in | 2026-11-16 | !18 | Anthropic Claude |
| T-19 | Improve 360° stitch seams after the first phone test | 2026-11-17 | !19 | Anthropic Claude |
| T-20 | In-app 360° viewer for stitched photos | 2026-11-17 | !20 | Anthropic Claude |
| T-21 | Improve 360° stitching of plain ceilings and brightness after the second phone test | 2026-11-18 | !23 | Anthropic Claude |
| T-22 | Align overlapping 360° shots using image features, and during capture prompt to return the lens to the start spot and wait briefly for metering | 2026-12-04 | !33 | Anthropic Claude |
| T-25 | Add a sharpness gate for saved/selected photos and retune scoring calibration and lighting constants on 177 SPAQ smartphone photos | 2026-11-20 | !29 | Anthropic Claude |
| T-32 | Walk-throughs that connect several 360° spots, with background stitching and the 360° album | 2026-12-04 | !33 | Anthropic Claude |

T-12 (#7) was merged before T-13 began. State transitions: Idle → Loading → Result on a current successful score, or Loading → RecoverableError on a current failure. A new score retries from error; cancel, mode change, capture, or leaving the screen returns to Idle. Stale results are discarded when the camera generation or settings change. T-13 drives the card from these states and adds an in-card Retry action. The 2026-10-31 UI reference guides the bottom camera controls, expandable dimension bars, direct photo actions, first-use explanation, permission recovery, photo feedback, and settings/history. The first five reference screens guide onboarding, Manual score card, expanded score drawer, Live Fix it / Undo card, and recoverable scoring error. The next four guide captured-photo confirmation, imported-photo feedback, settings/history, and camera-permission recovery. Captured photo scores stay on the confirmation page; imported photo scores open the feedback page. The emulator was checked for compact and expanded score layouts, captured-photo confirmation with a real score, settings/history, and the denied-permission page. Imported-photo feedback still requires a device interaction check. Cloud AI Compose is off by default and still requires confirmation before sending a frame.

T-09 to T-11 were delivered together on one branch. Issue #18 tracks the one-tap Fix it / Undo part (AC-06, AC-07). The scopes of #6 to #9 were updated on GitLab on 2026-10-31 to build on this work. Task numbering now assigns #7 and #8 to T-12 and T-13; the previously numbered T-12 and T-13 move to T-14 and T-15.

T-15 now includes the complete confirmed three-style enhancement, local quality checks, in-viewport comparison/expansion, selection-aware saving, cancellation and recovery. Implementation uses OpenAI Codex assistance. Validation results and remaining device/photo calibration work are recorded in docs/TESTING.md. T-15 was merged as !16 on 2026-11-09.

T-05 was merged as MR !6 on 2026-10-27. Its import task is complete, while the prototype gaps it documented remain unresolved. T-06 was merged as MR !9 on 2026-10-27; it provides randomized sample-score presentation and Manual/Live UI only. Real photo scoring and calibration remain pending. Both tasks are listed under Done.

T-06 used OpenAI Codex assistance; generated code includes the required inline attribution. The debug build and selected API 36 emulator checks for T-06 are recorded in [docs/TESTING.md](./docs/TESTING.md).
