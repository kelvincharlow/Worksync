# Frontend review package

> Historical milestone package. See [latest integration review](latest-integration-review.md) for the consolidated 4 December 2026 scope, current policy and review gates. Earlier test totals below describe their original runs.
Status: V2 frontend implementation and combined verification are complete locally as of 3 December 2026. Changes are uncommitted and unpushed. This package requires the separately reviewed Projects V13 backend contract; it is not a statement that V2 is merged or deployed.

## Implemented frontend for review

- Active users can open My Projects, including explicit project participants with system ADMIN role; Administration remains a separate permission-aware destination.
- Sidebar: responsibility Overview; My Assigned Tasks for Manager/Lead/Developer; Planning; enabled Views; Bugs; Milestones; Team & Access; Owner/Manager Project Configuration/Settings; Member Preferences. No active project means no project sidebar. Viewer only safe delivery.
- /my-work keeps its URL but becomes explicitly task-assignee scoped (type=TASK&assignedToMe=true); existing creator/Owner identity never substitutes for assignee.
- Planning remains creation/organization; Views provides All Project Work/My Work and List/Board for enabled presentations. Reuse current work-items query and server transitions. Legacy /list and /board remain valid. No new endpoint, arbitrary-user filter or fabricated board totals.
- Disabled List/Board remain disabled. My Tasks remains available via existing queue even when optional views are off. Saved Member preferences remain honored where supported.
- Reusable heading/empty-state components and consistent accessible controls. Keep original safe DTOs, real authentication and server errors.
- Tests: role navigation, Admin membership, actor-bound HTTP query, scope/presentation consistency, disabled views, archived reads, switching/pagination, keyboard/mobile. Published-app tests use disposable data only.

## Implemented six-step setup and configuration

1. Project Basics retains all eight fields and revalidates corrected required names.
2. Management Methodology persists SIMPLE_TASKING; Agile is unavailable. Methodology becomes read-only after creation.
3. Work Structure keeps TASK/BUG enabled and offers optional EPIC/STORY through the real configuration API.
4. Team Members preserves eligible-user lookup, Owner/MANAGER creation and required single MEMBER responsibility.
5. Review describes the already-saved Project and actual team/configuration.
6. Views and Launch persists optional List/Board selections, refreshes permissions and only then opens the Owner workspace.

Account-bound checkpoint recovery retains the existing project ID, rechecks Owner access and reloads authoritative backend configuration/membership. Back/retry/refresh does not create a second Project. No draft/finish endpoint, impersonation or membership editing/removal is invented.

Project Configuration displays persisted read-only Simple Tasking, mandatory TASK/BUG and editable optional structures/views. Unsaved state, local discard, loading, server errors and authorization loss are explicit. Archived mutations remain rejected.

## Implemented usability and visual corrections

- Native keyboard-operable work/Bug/child links and safe same-project return navigation preserve originating scope, filters, presentation and page.
- Task-under-Story children remain visible without adding another hierarchy level. Planning shows authoritative parent context; mobile Board has reachable status navigation with page-scoped counts.
- Permission-aware Owner next steps and distinct responsibility-specific queues use real API data. Assigned bugs accurately labels the existing backend count, including submitted fixes.
- Existing FIX_SUBMITTED history evidence and safe participant names appear before deliberate independent verification. This display does not fix or alter backend description storage or fixer eligibility.
- Responsive Team table access, scoped loading announcements, consistent wizard typography, deliberate milestone achievement and Viewer-safe unpublished delivery states are preserved.

## Dependency and verification

The frontend PR depends on persisted methodology, strict create validation, mandatory core-type enforcement and V13 from the backend PR. Do not activate its wizard against the old backend, which rejects the new methodology property. Existing lifecycle and record-specific server authorization remain authoritative.

Verified in the combined local integration: 174 frontend assertions; 104 existing browser scenarios plus five additional independently authenticated Owner/Technical Lead/Developer/QA/Viewer checks (109 total); Release build/publish; OpenAPI/reference/action parity and git diff --check. All six project roles, including additional Manager, were covered. Browser infrastructure used disposable PostgreSQL and published frontend assets. The previous logout-dialog timeout did not reproduce in the serial combined acceptance run.

Six existing frontend build warnings and the optional wasm-tools optimization notice remain. Targeted keyboard/mobile/contrast checks are not a formal accessibility certification. Large-project child discovery still uses the existing first-100-record read; expanded hierarchy and changed Bug aggregates require shared contracts.

Frontend developer review of screens, checkpoints, role navigation and workflows is required before merge. Original worktrees/backups and normal services/databases remain unchanged. No publication or deployment is authorized by this document.

## Subsequently approved workflow refinement (separate local branch)

The feature/v2-workflow-frontend worktree builds on this V2 baseline. Planning now uses page-scoped organization
cards with authoritative Story/Epic context. Views separates Task tracking from specialized Bug tracking; its Task
query is database-filtered, with All Project Work read-only and My Work progress arrows available only for the current
assignee. Forward/back controls use existing transitions; they never allow TODO directly to IN_REVIEW.

QA has no Planning navigation. Its Views query only designated verification or own-report Bugs using existing
exclusive server filters and accurate totals; it does not fetch ordinary Task records for Views. The existing
backend internal read permissions are not revoked. Bugs retain specialized fixer/triage/independent-verifier actions.

Epic/Story creation has no assignee picker. The current Task form selects an optional User story and derives its
Epic through that Story. Story creation selects an optional Epic. The work detail card resolves the authoritative
Epic → Story → Task → Subtask chain through existing same-project reads; failed context loads show a retry state,
never a false standalone label. Approved parent PATCH controls change/clear Story and Task parents for current
planners. Existing independent RELATES_TO associations remain intact and appear separately under Other associations;
new generic link creation is no longer offered by this UI. Structured subtasks have Title and optional Description,
preserve confirmed-save retry behavior, and appear as responsive detail cards with actual assignee/status and Open/Edit.

These changes depend on the separately agreed Work Items backend guards in feature/v2-workitems-workflow. The
running development integration was not overwritten or restarted. Backend description/fixer changes remain deferred.


## Additional approved official Task planning policy

Developer creation controls and obsolete self-creation dialog mode removed. Planning remains readable; existing assigned-work navigation, content updates, progress and specialized Bug reporting remain supported. UI requires a current planning role as well as backend creation capability. The corresponding backend rejects direct Task/subtask creation and assignment requests. Suggest Task remains deferred. No frontend identity simulation or database fixtures enter application state.


### Planning table hierarchy alignment

Planning resolves only the actual parentId chain, ordered Epic → User story → parent Task. Task rows with a Task parent are labeled Subtask. Stories show their parent Epic; Epics retain structure-only columns. Older independent associations appear separately as Other links, and matching inherited records are not repeated. A missing or invalid ancestor shows Hierarchy unavailable rather than a false standalone label; a separate association lookup failure does not hide a valid parent chain. Database filters, pagination, totals, authorization and Open actions are unchanged.


### Six-step setup visual consistency

The current local wizard uses a single setup canvas with horizontal icon progress, large chapter headings, split Basics/timeline layout, visual methodology choices and a two-column work-type grid. Review uses a project hero and grouped real data. Back/Continue/Launch actions stay unobstructed. All six original stages remain: Basics, Methodology, Work Structure, Team, Review, Views and Launch. The eight project fields, strict validation, saved-project identity, account-bound checkpoints, authoritative recovery and duplicate-creation protection are unchanged.

Methodology uses readable available/coming-later cards. Core Tasks/Bugs are non-toggleable; optional Epics/Stories and List/Board use accessible native switches. Team selection retains current ACTIVE eligible participants and required MEMBER responsibility. Review groups the saved project, schedule, work types, optional brief and actual team instead of repeating empty cards. List/Board choices include decorative layout previews, not fabricated work records. Launch still waits for persistence and fresh permissions.

Verification: 228 frontend assertions; 103 browser scenarios (17 wizard, 17 configuration, 17 Team & Access, 52 acceptance); Release build/publish and diff check. Wizard browser checks cover all six stages at 1280px, 820px and 390px, including keyboard access and no overflow. A configuration test reused an Owner token after logout; API checks now use the active authenticated session, preserving actual authorization assertions. No Auth, Projects, Work Items production code or migration was changed for this visual work.
