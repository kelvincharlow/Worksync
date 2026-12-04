# Latest V2 integration for team review

Review branch: `integration/v2-latest`, based on `origin/main` commit
`4d0a0748fa6942608157b85a5bad7db20727ff8a`. This work is prepared for a draft PR;
it is not merged or deployed. The older review packages record earlier milestones.

## Projects and migration

- Persist create-time/read-only SIMPLE_TASKING. Omission defaults it; explicit null,
  unsupported Agile, unknown values and incorrect JSON types are rejected.
- TASK and BUG are mandatory; EPIC/STORY are optional. Explicit configuration must
  retain both core types; omitted collections preserve existing settings.
- Add V13 only. It defaults methodology and inserts missing core pairs for existing
  projects, including archived projects, preserving status, views and optional types.
  V1–V12, users, memberships, ownership, work records and history are unchanged.
- Preserve PROJECT_CREATE checks, current account/membership authorization, lifecycle
  lock ordering, Owner/MANAGER invariants and Viewer-safe DTOs.

## Approved Work Items policy and progress

- Owner/Manager/Technical Lead create and assign official Tasks. Developers cannot
  create Tasks or subtasks, including self-assigned requests. QA/Viewer are excluded.
- Only the current Task assignee progresses it, including when the caller is an Owner,
  Manager or Lead. Management details remain editable by authorized planning roles.
- Epics and Stories are unassigned structures. Existing legacy assignments are not
  rewritten. Task/Story parent and independent Epic associations use existing APIs.
- Task-progress reads return totalTasks/doneTasks for main Tasks from all creators,
  including unassigned Tasks and Story-parented Tasks. Task-parented subtasks and
  non-TASK types are excluded. Only DONE is complete; no Tasks is not 100% completion.
- Progress is internal-only, requires ACTIVE status and VIEW_INTERNAL_WORK, and is
  available for authorized archived reads. ADMIN/PROJECT_CREATE alone grant no access.
- Specialized Bug lifecycle, reporter/fixer eligibility and independent verification
  are unchanged. The proposed description-preservation/fixer changes are **deferred**.

## Frontend

- Six-step wizard persists methodology, core/optional types, team and Views, with
  account-bound checkpoints and no duplicate project creation on retry/recovery.
- Planning navigation belongs to Owner/Manager/Lead. Developer/QA retain authorized
  read-only legacy routes where the backend allows them, without creation controls.
- Planning organizes work and provides explicit Open actions. Task detail supports
  authorized editing, current-assignee status changes and existing subtask editing.
- Task Views are separate from specialized sidebar Bugs. Views titles are deliberately
  non-clickable and contain no Open/action column or repeated Epic/Story annotations.
  All Project Work monitors; My Work is authenticated-assignee scoped and offers only
  valid progress transitions. Developers cannot switch to other users' Task Views.
- Bugs retains role-filtered database queues, independent lifecycle actions, and its
  List/Board/filter context. QA and Viewer privacy remain enforced server-side.
- Team & Access, configuration toggles, role workspaces, accessibility and responsive
  layouts use existing safe API fields; no email directory or impersonation is added.
- My Projects supports membership summaries, search, complete pagination, cards/list,
  explicit workspace entry and visible-page task-only progress with bounded requests.
  Viewer cards never request internal progress. No overdue Tasks or participant avatars
  are fabricated from unavailable backend fields.

## Review gates and remaining limitations

Kelvin reviews Projects/V13/contracts. Phoebe reviews Work Items authorization changes,
new task-progress reads and test compatibility changes. The frontend developer reviews
screens, accessibility, navigation and recovery behavior before merge.

Milestone-to-Work-Item persistence, arbitrary parent changes/unlink, Suggest Task,
Agile methodology, Bug description preservation/fixer eligibility changes, and additional
Viewer publication are not implemented by this branch. Existing link deletion is not
advertised as usable where browser DELETE CORS is unsupported. No applied migration is edited.

## Publishing and rollout

Only this review branch is pushed. A branch-specific Vercel deployment guard disables
its automatic previews without changing main or other branch rules. No production
settings, databases or deployment are changed. Merging remains a separate team decision.

Before any future rollout, reserve migration allocation again, verify the production
Flyway history/checksums, take and restore-test a current backup, rehearse V13, and deploy
compatible backend contracts before the frontend. Do not roll an old backend back across
the mandatory-core policy without reviewing the compatibility implications.

Verification results are recorded in the draft PR from the consolidated source.

## Consolidated verification — 4 December 2026

- Maven clean verify: 1,093 passed, zero failures/errors/skips. Projects: 593; Users: 227; Work Items: 146 (including 17 task-progress cases).
- Fresh and populated V12→V13 migration tests: 2 passed; Flyway through V13 and Hibernate validation passed. Existing V1–V12 unchanged.
- Frontend harness: 200 assertions passed; Release publish passed.
- Published-app browser tests: 193 scenarios passed across workflow (49), launcher (22), team (17), wizard (11), configuration (17), usability (15), visual (10) and broad acceptance (52).
- Three browser suites were aligned with the approved non-clickable Views behavior; task visibility, assignee scope, missing links/actions and safe historical return-context coverage remain explicit. No application behavior was changed to accommodate tests.
- OpenAPI 3.0.3: 531 local references, 61 unique operation IDs, parity with 26 ProjectAction values.
- git diff --check, sensitive-artifact scan and the branch-specific deployment guard passed.
- Tests used separate disposable PostgreSQL databases and generated authenticated accounts. No development/production records or credentials were imported into tests or source.

Existing frontend nullable/build optimization warnings remain; these are not test failures. Automated keyboard/responsive checks are not a formal accessibility certification.
