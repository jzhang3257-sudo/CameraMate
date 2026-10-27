# Plan

**Owns:** the current task and what comes next.
**Does not own:** required behavior (see [spec.md](./spec.md)); how the app is built (see [design.md](./design.md)).

**Only this file activates work.** A task may be started, by a teammate or an AI assistant, only when it appears under **Active Tasks**.

**Due:** M1 · Update whenever a task starts, finishes, or is blocked.

[Back to INDEX](./INDEX.md)

---

## Current Milestone

**M1**, due **2026-10-23** · Coordinator and Product Owner: see [docs/ROLES.md](./docs/ROLES.md)

**Goal:** Implement the camera workflow and shared model interfaces, including permission handling, preview, capture/save, photo selection, Manual/Live mode selection, and a common structured scoring result.

## Active Tasks

Keep this list short. Each team member should have no more than one or two active tasks.

| ID | Task | Implements | Owner | Issue / Branch |
|----|------|------|-------|----------------|
| T-04 | Document the current UI, state, camera, scoring, image-handling, and technology design from the approved specification and wireframes; keep the source PDF local and ignored | `design.md` | Junkai Zhang | `docs/T-04-design-documentation` |
| T-05 | Import camera prototype and document integration gaps | Partial AC-02, AC-03, AC-07, AC-09, AC-10 | Jingqi Xu | [#1](https://git.doit.wisc.edu/cdis/cs/courses/cs407/fa2026/teams/T_30/T_30-project/-/work_items/1) / `feature/T-05-import-camera-prototype` |

T-05 uses OpenAI Codex assistance for prototype development, migration and documentation. It remains active pending teammate review and merge. No fresh migration build or device test has been performed.

## Next

| ID | Task | Implements | Owner |
|----|------|------------|-------|

Scoring development is deferred and remains unimplemented; follow-up ownership and scheduling are not yet confirmed.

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

Move tasks here when they are merged. Record AI assistance for each task as required by the CS407 Use of Generative AI Policy; cite AI-assisted code in the code itself using the policy's required format.

| ID | Task | Completed | Merge Request | AI Assistance    |
|----|------|-----------|---------------|------------------|
| T-01 | Create initial Android app project | 2026-10-26 | !2 | No AI Assistance |
| T-02 | Complete README, specification, milestone roles, and team conventions | 2026-10-26 | !3 | No AI Assistance |
| T-03 | Add CameraMate app logo | 2026-10-26 | !4 | No AI Assistance |
