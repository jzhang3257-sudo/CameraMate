# Conventions

**Owns:** how the team writes documents and code and merges changes.

**Due:** M1 · Revise as a team if a convention isn't working.

[Back to INDEX](../INDEX.md)

---

## Documentation

- **One file, one job.** Put information in the file that owns it (see [INDEX](../INDEX.md)) and link to it elsewhere instead of copying it.
- **Use IDs to connect files:** `US-xx` for user stories and `AC-xx` for acceptance criteria (both in [spec.md](../spec.md)), and `T-xx` for tasks (in [plan.md](../plan.md)).
- **Spec before code.** If a change alters required behavior, update [spec.md](../spec.md) first.
- **Keep plan.md current.** Update it when you start, finish, or get blocked on a task.
- Documentation changes go through merge requests, just like code.

## Team Communication

- **Channel:** WeChat group, online meetings, and in-person meetings.
- **Meetings:** Online meetings on Saturday or Sunday evenings, scheduled through the WeChat group.
- **Response time:** Reply to teammates within 12 hours on weekdays and within 6 hours on weekends and holidays.

## Git Workflow

- `main` must always build. Do not commit directly to `main`.
- Create one branch per task, named with its task ID: `feature/T-03-add-task`, `fix/T-07-empty-list-crash`.
- Merge into `main` through a **merge request** reviewed by at least one other team member.
- Each merge request description states:
  - the task it completes (e.g., `T-03`),
  - the acceptance criteria it implements (e.g., `AC-01, AC-02`), and
  - how it was verified.

## Commit Messages

Write short, imperative messages that describe the change: `Add task detail screen`, `Fix crash when list is empty`.

## Code Style

- Follow the [Kotlin coding conventions](https://kotlinlang.org/docs/coding-conventions.html) and the [Jetpack Compose API guidelines](https://developer.android.com/develop/ui/compose/api-guidelines).
- Use `PascalCase` for classes, interfaces, ViewModels, screens, and `@Composable` functions; use `camelCase` for functions, properties, and variables; use `UPPER_SNAKE_CASE` for constants; use lowercase names without underscores for packages.
- Keep business logic out of UI code; place it in state holders (e.g., ViewModels) or repositories.
- Keep user-facing text in resource files (e.g., `strings.xml`), not hard-coded in UI code.
- No additional team-specific conventions at this time.

## Working with AI Assistants

- Follow the CS407 Use of Generative AI Policy, including its citation format for AI-assisted code.
- Point the assistant to [INDEX.md](../INDEX.md) first, then give it only the files relevant to the task.
- Ask an assistant to work only on a task that is active in [plan.md](../plan.md).
- Review and understand all AI-generated code before committing it. Every team member must be able to explain any code in the repository.

## Definition of Done

A task is done when:

1. the code builds and the checks in the [README](../README.md#checks) pass,
2. its acceptance criteria are verified and recorded in [TESTING.md](./TESTING.md),
3. the merge request has been reviewed and merged into `main`, and
4. [plan.md](../plan.md) has been updated, including AI assistance used.
