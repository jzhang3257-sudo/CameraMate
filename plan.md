# Plan

**Owns:** the current task and what comes next.
**Does not own:** required behavior (see [spec.md](./spec.md)); how the app is built (see [design.md](./design.md)).

**Only this file activates work.** A task may be started, by a teammate or an AI assistant, only when it appears under **Active Tasks**.

**Due:** M2 · Update whenever a task starts, finishes, or is blocked.

[Back to INDEX](./INDEX.md)

---

## Current Milestone

**M2**, due **2026-11-06** · Coordinator and Product Owner: see [docs/ROLES.md](./docs/ROLES.md)

**Goal:** Deliver Manual scoring and supported one-click camera adjustment/reset (AC-04 to AC-07, AC-12), with the UI and implementation organized for continued M2 development.

## Active Tasks

Keep this list short. Each team member should have no more than one or two active tasks.

| ID | Task | Implements | Owner | Issue / Branch |
|----|------|------|-------|----------------|
| T-15 | Route captured or selected photos to analysis and AI enhancement | AC-14: three-style request, local previews, comparison, selection/save and recovery | Jingqi Xu | [#6](https://git.doit.wisc.edu/cdis/cs/courses/cs407/fa2026/teams/T_30/T_30-project/-/work_items/6) |
| T-18 | Guided spherical panorama capture and on-phone stitching for 360° walk-in | AC-15: sphere shot plan, sensor-guided auto capture, exposure/white-balance lock, app-private shots with pose manifest. AC-16: on-phone stitching into a 4096 × 2048 Photo Sphere JPEG | Junkai Zhang | `feature/T-18-sphere-panorama-capture` |
| T-20 | In-app 360° viewer for stitched photos | AC-17: sphere viewer with drag, pinch, double-tap reset and motion mode, opened from the stitched result | Junkai Zhang | `feature/T-20-panorama-viewer` |
| T-19 | Improve 360° stitch seams after the first phone test | AC-16 (T-19 points): seams that avoid objects, wide brightness blend at seams, textureless shots follow matched neighbours | Junkai Zhang | `fix/T-19-stitch-seams` |

## Next

| ID | Task | Implements | Owner | Issue |
|----|------|------------|-------|-------|
| T-14 | Organize camera capture responsibilities | Reusable camera capture/preview components | Jingqi Xu | [#5](https://git.doit.wisc.edu/cdis/cs/courses/cs407/fa2026/teams/T_30/T_30-project/-/work_items/5) |
| T-16 | Explain photo handling before first analysis | Route-specific privacy explanation and cancel choice | Chunyu Song | [#9](https://git.doit.wisc.edu/cdis/cs/courses/cs407/fa2026/teams/T_30/T_30-project/-/work_items/9) |

These M2 tasks are queued in GitLab and should be moved into Active Tasks as capacity opens, keeping each member to no more than one or two active tasks.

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
| M4 | 2026-12-04 | Refine usability and reliability, validate supported phones, and prepare a reproducible final demonstration | AC-01 to AC-13; QR-01 to QR-04 | [ ] |
| Final | Poster due 2026-12-09; demos 2026-12-08 to 2026-12-10 | Submit the final poster and demonstrate a polished CameraMate build with documented results and limitations | AC-01 to AC-13; QR-01 to QR-04 | [ ] |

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
| T-09 | Compare and prototype single-photo scoring options | 2026-10-31 | Merged from `feature/T-09-11-on-device-scoring` | Anthropic Claude |
| T-10 | Define the photo scoring result format | 2026-10-31 | Merged from `feature/T-09-11-on-device-scoring` | Anthropic Claude |
| T-11 | Connect one photo to the selected scoring model | 2026-10-31 | Merged from `feature/T-09-11-on-device-scoring` | Anthropic Claude |
| T-12 | Add ViewModel state for photo scoring | 2026-10-31 | Merged from `feature/T-12-scoring-viewmodel` | OpenAI Codex |
| T-13 | Display photo scores and shooting guidance | 2026-10-31 | Merged from `feature/T-13-UI-Adjustment` | OpenAI Codex, Anthropic Claude |
| T-17 | Fix camera preview and navigation bugs after the UI update | 2026-11-16 | !17 | Anthropic Claude |

T-12 (#7) was merged before T-13 began. State transitions: Idle → Loading → Result on a current successful score, or Loading → RecoverableError on a current failure. A new score retries from error; cancel, mode change, capture, or leaving the screen returns to Idle. Stale results are discarded when the camera generation or settings change. T-13 drives the card from these states and adds an in-card Retry action. The 2026-10-31 UI reference guides the bottom camera controls, expandable dimension bars, direct photo actions, first-use explanation, permission recovery, photo feedback, and settings/history. The first five reference screens guide onboarding, Manual score card, expanded score drawer, Live Fix it / Undo card, and recoverable scoring error. The next four guide captured-photo confirmation, imported-photo feedback, settings/history, and camera-permission recovery. Captured photo scores stay on the confirmation page; imported photo scores open the feedback page. The emulator was checked for compact and expanded score layouts, captured-photo confirmation with a real score, settings/history, and the denied-permission page. Imported-photo feedback still requires a device interaction check. Cloud AI Compose is off by default and still requires confirmation before sending a frame.

T-09 to T-11 were delivered together on one branch. Issue #18 tracks the one-tap Fix it / Undo part (AC-06, AC-07). The scopes of #6 to #9 were updated on GitLab on 2026-10-31 to build on this work. Task numbering now assigns #7 and #8 to T-12 and T-13; the previously numbered T-12 and T-13 move to T-14 and T-15.

T-15 now includes the complete confirmed three-style enhancement, local quality checks, in-viewport comparison/expansion, selection-aware saving, cancellation and recovery. Implementation uses OpenAI Codex assistance. Validation results and remaining device/photo calibration work are recorded in docs/TESTING.md. T-15 stays active pending the outstanding acceptance checks and team review; the user requested commit and push to the current branch on 2026-11-02; branch rename and merge remain outside this task.

T-05 was merged as MR !6 on 2026-10-27. Its import task is complete, while the prototype gaps it documented remain unresolved. T-06 was merged as MR !9 on 2026-10-27; it provides randomized sample-score presentation and Manual/Live UI only. Real photo scoring and calibration remain pending. Both tasks are listed under Done.

T-06 used OpenAI Codex assistance; generated code includes the required inline attribution. The debug build and selected API 36 emulator checks for T-06 are recorded in [docs/TESTING.md](./docs/TESTING.md).
