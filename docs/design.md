# Design

**Purpose.** One person tracks yearly goals: define them, break them into subgoals, comment on progress daily or weekly, and see early when one falls behind.

**Not goals.** Several users, access from the internet, reminders, reading YouTube automatically.

## Approaches considered

| Approach | Why not / why |
|---|---|
| Existing goal tracker (TypeScript) | Close fit, but another stack to maintain |
| Task manager such as Vikunja | No yearly view or check-in rhythm |
| **Own app, Kotlin and Spring Boot** | Chosen: exact fit, familiar stack |

## Rules

- **Goal:** belongs to one year and category. Without a due date it ends on 31 December. It starts on 1 January, or on the day it is added if the year has begun.
- **Progress:** a number from start to target in either direction, completed subgoals, or a percentage. One value per day; a second one corrects the first.
- **Pace:** progress is compared with the share of the goal's time that has passed. More than 5 points below is "Behind". The last change is shown next to it, because even progress is rare.
- **At target** does not close a goal. A yearly average can still move, so closing is a manual step.
- **Subgoal:** belongs to a day, week (from Monday) or month, optionally several times. Unfinished ones count as missed. Single ones can be moved to the current period.
- **Repeating subgoal:** entries are created when a page is opened, also for periods in between. All future repetitions count as planned, so 100% means the whole plan is done.
- **Weight app:** `previousBlock` from `/api/dashboard` is read at start-up, daily at 07:15 and on request. Blocks ending after the goal are ignored, so the final value is the last full 14-day block of the year. If the app does not answer, the last value stays.

## Technical choices

- One container, server-rendered pages. htmx only avoids full reloads; everything works without it.
- Own `goals` schema, managed by Flyway, so a shared database is not disturbed.
- No login by choice. Changes sent from other websites are refused by comparing `Origin` with `Host`; a reverse proxy must therefore pass the original `Host`.
