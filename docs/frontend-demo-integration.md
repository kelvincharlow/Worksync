# Frontend demo integration

Baseline: `origin/main` at `c730810bc45a1257def0fde090131414ff44fdc9` (PR #32).
Implementation branch: `fix/frontend-demo-integration`.

This is focused collaborative support for the existing Blazor UI. No backend,
Flyway, authentication implementation, production database, deployment setting or
workflow change is included. The six-step wizard, styling, logo and sidebar shell
are retained. No incomplete feature branch is merged.

## Colleagues' work reviewed

- `origin/front-end-setup` at `0461af7` is already included in main through PR #32.
  Its API clients, wizard, layout, authentication lifetime fix and admin permission
  flow are reused.
- `origin/feature/work-items-frontend` at `001593c` is already an ancestor of main.
  Existing Planning, Work Item detail, Bugs, summary and delivery clients/pages are
  reused, rather than replaced.
- `origin/feature/project-creation-flow-fix` at `2461f53` contains seven model/name
  changes based on an older frontend. It does not fix the response-action parsing or
  replace the in-memory navigation service. It was inspected but not merged or
  cherry-picked over main's newer API wiring.
- Other fetched frontend/deployment branches were identified; no deployment branch
  or unfinished branch was merged.

## Confirmed causes and corrections

### Wizard Step 3

The backend returns implemented ProjectAction strings such as `VIEW_PROJECT` and
`ADD_PROJECT_MEMBER`. The frontend enum omitted these values, so a successful 201
response could fail JSON deserialization, losing the ID and leaving Step 3 stuck.
The API client also discarded all creation fields except `name`.

The enum now matches the backend, and creation sends the complete supported brief
and dates. A real PostgreSQL/browser check additionally found that explicitly null
optional strings are rejected by the backend's strict string deserializer. The
creation client now omits absent values locally, without changing global JSON or
backend behavior. This explicit-null contract discrepancy should be reviewed by
Projects separately; it is not silently repaired in the backend here.

The ID is retained before eligible-user lookup. Step 4 loads/retries the dedicated
project endpoint with database pagination and never recreates a known project.
Back/Forward reuses the ID; persisted basics are read-only on return. An ambiguous
creation outcome is not blindly retried: users must check My Projects. There is no
backend idempotency key, so this does not promise cross-tab/restarted-wizard
idempotency. Finishing refreshes actual projects/permissions and opens Overview.

All three team roles use the existing backend member endpoint. MEMBER requires one
responsibility. Additional MANAGER/VIEWER requests omit responsibility. No removal
operation is presented as functional. Member-list responses are pages, not arrays;
the selector now reads all pages. Eligible-user lookup never uses Admin Users APIs.

### Sidebar and Home

The wizard used ProjectApiService while MainLayout and Home injected IProjectService
backed by InMemoryProjectWorkspaceService. That split meant real creations did not
populate navigation. Home also rendered a static welcome/draft/sample view instead
of its available project collection.

Runtime in-memory registrations/fallbacks are removed. ProjectWorkspaceContextLoader
loads paginated `/projects`, project details and `/permissions/me`. Home renders real
project summaries, and sidebar switching/restoration uses the same context. No grant
of PROJECT_CREATE or ADMIN role is treated as project membership. Members without
creation permission can navigate their own projects. Creation requires an explicit
permission, including for ADMIN; ADMIN alone never enables it.

ProjectAction controls project navigation. Permissions-load failures do not fall
back to a potentially stale permissive projection. Account changes during an async
workspace load are checked before publishing that load. Sidebar load errors are
shown rather than silently falling back to demo projects.

Empty optional configuration means disabled, rather than enabling every feature.
List/Board are not displayed or opened when disabled. Planning remains the internal
work-list entry point. Links to unfinished pages and the nonfunctional sample/draft
banner are not offered as working features. Wizard approach selections are labeled
informational; optional toggles cannot pretend to persist unsupported configuration.

### Work Items and admin

Existing HTTP Work Items/Bugs pages are retained. Detail navigation returns to
Planning rather than disabled List. The backend's current work-list controller
accepts status/type filters, but does not implement priority/assignee filtering;
these controls are disabled with an explanation and unsupported service calls fail
explicitly instead of silently showing unfiltered results.

The existing admin approval/grant flow is reused. A revoke action is added. Both
permission operations refresh the selected user's current permission collection
before adding/removing only PROJECT_CREATE. Backend authorization remains
unchanged. This is still a full-replacement backend API, not an atomic per-permission
patch; concurrent administrative editing needs separate coordination.

## Verification

Commands from repository root:

```sh
dotnet run --project frontend.DemoTests/DemoTests.csproj -c Release
dotnet build frontend/Worksync.Frontend.csproj -c Release
dotnet publish frontend/Worksync.Frontend.csproj -c Release --no-build
node --check frontend.Tests/browser/demo-integration.mjs
node frontend.Tests/browser/demo-integration.mjs
git diff --check
```

The executable regression suite links the actual services/models/wizard code and
uses isolated HTTP/storage fakes. It exits nonzero on an assertion failure. Eighteen
checks passed: action parity, response parsing, complete creation payload, paginated
projects/members, disabled configuration, permission failure, explicit organization
grants, eligible-user retry, Back/Forward duplicate protection, ambiguous creation
protection and safe handling of 400/401/403/404/409.

The Chrome runner serves the Release publish against a real isolated Spring Boot
backend and PostgreSQL 17. Eleven browser scenarios passed:

1. Admin approves a pending user and explicitly grants PROJECT_CREATE through UI.
2. Steps 1–3 create once; injected eligible-user 503 is retried using the saved ID.
3. MANAGER, MEMBER/DEVELOPER and VIEWER persist and appear in Step 4.
4. Back/Forward and Steps 5–6 do not duplicate creation; sidebar opens the real project.
5. Planning lists an actual Task; its detail opens; Bugs lists an actual Bug.
6. Browser reload restores project context.
7. Project selector switches to another persisted authorized project.
8. A Member without PROJECT_CREATE lists and opens their project.
9. Viewer navigation omits internal work and internal summary.
10. ADMIN without membership is denied the private project.
11. Admin revokes PROJECT_CREATE; new creation is denied, existing ownership remains.

The runner generates temporary local accounts/credentials/JWT secret, activates only
fixture accounts in its own database, and points SMTP to an unusable loopback port.
Only the initial Admin fixture is provisioned directly; the demonstrated user's
approval and permission changes go through the UI and real endpoints. Task/Bug
records are seeded using real local APIs for read/detail acceptance. The runner
never configures production URLs or sends mail. Its finally block removes only its
uniquely named containers/network. Existing local WorkSync PostgreSQL is untouched.

Prerequisites: Docker, Node, installed Chrome and Playwright in an external directory:

```sh
npm install --prefix /private/tmp/worksync-browser-deps playwright@1.65.1
docker build -t worksync-demo-backend:local backend
WORKSYNC_BACKEND_IMAGE=worksync-demo-backend:local node frontend.Tests/browser/demo-integration.mjs
```

WORKSYNC_CHROME and WORKSYNC_BROWSER_DEPS override the executable/dependency path.
The investigation used the existing `worksync-render-review:local` image; backend
source has not changed between that inspected rehearsal source and current main.
Fresh isolated backend startup also exercises Flyway and Hibernate validation.
No full Maven test suite or live production demo is claimed here.

Release build/publish pass. Six existing MudBlazor analyzer warnings remain in
Work Items/Bugs components. Optional wasm-tools native optimization is unavailable
locally; publish completes with its recommendation. JavaScript syntax and diff
whitespace checks pass.

## Remaining scope and decisions

- No active frontend data path uses the in-memory service. Its implementation and
  interfaces are retained, unregistered, for the frontend owner's later cleanup.
- General team management, configuration/settings/milestone/preference screens and
  other unimplemented routes are not invented. Step 4 adds members; removal remains
  unavailable. Draft saving and project feature activation are not implemented.
- LIST/BOARD/optional work-type activation remains disabled under current Projects
  policy. Existing Work Items mutation buttons retain the colleague's role-based
  checks and backend enforcement. Projects effective actions do not yet advertise
  the newly implemented M3 mutation capabilities; unifying that capability contract
  requires Projects/Work Items agreement. No new Work Items permission is granted here.
- Work Items archive/write concurrency coordination remains separate backend work.
- The earlier auth lifecycle investigation/patch remains private and unintegrated;
  this branch preserves main's PR #32 auth implementation and does not broaden into
  refresh/session race fixes.
- Recheck Vercel/Render versions after an approved deployment; all acceptance above
  is local and does not establish that production serves these changes.

No merge or deployment is authorized by this change. Commit/push is limited to the
reviewed demo-integration branch after verification.
