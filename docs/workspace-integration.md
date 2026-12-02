# Projects / Work Items / frontend integration review

This integration is based on main at `c730810bc45a1257def0fde090131414ff44fdc9`.
It combines API-backed Blazor workflows with Projects configuration activation and
Work Items personal queues and lock-aware mutations. It does not deploy services. The branch-specific `git.deploymentEnabled` guard in
`frontend/vercel.json` disables automatic Vercel deployment only for
`integration/projects-workspaces-stage1`; the existing rule, main and other branches
retain their previous behavior.

## Owner review boundaries

- Projects: supported configuration, TASK/BUG creation defaults, V12 compatibility,
  capability calculation, effective MEMBER preferences and shared mutation guard.
- Work Items/Bugs: creation-type enforcement, personal database queries, mutation
  transactions, specialized Bug operations and publication-safe delivery responses.
- Frontend: existing clients/wizard retained and connected to real endpoints,
  management pages, role workspaces, Planning/List/Board, setup recovery and UI cleanup.
- Users/Auth/Notifications backend source and existing migrations are unchanged.
  Users V7 permission/lifecycle protection remains authoritative.

Review `ProjectAccessService.lockForMutation(projectId, actorId, action, creationType)`
with both backend owners. It joins a writable READ_COMMITTED transaction, obtains
Users lifecycle protection before the Project lock, refreshes current authorization,
then validates archive/configuration state before Work Items reads/locks. The Project
lock remains held until the caller commits. `creationType=null` does not require an
existing record's type to remain enabled; record-specific permissions still apply.

## Migration and compatibility

V12 inserts missing EPIC/STORY/TASK/BUG configuration rows for EVERY existing project,
including partially configured and archived projects. It may override intentional
pre-migration disabled-type selections; review that compatibility policy before rollout.
Existing views, project status, membership, work and history records are unchanged.
New projects default to TASK/BUG in application code. Empty type selections block new
creation but permit authorized completion of existing records. Applied migrations
must never be edited, repaired, cleaned or reordered as part of this rollout.

Before upgrading any environment: inspect Flyway history/checksums and pending versions,
pause all old writers, take a protected full database backup, verify a complete restore
on disposable PostgreSQL, rehearse the reviewed artifact and validate preservation.
Use normal Flyway startup, then Hibernate validation. Do not keep old writers running
beside the new configuration enforcement. Keep recovery artifacts until rollout approval.
Rollback requires controlled service stop and an approved backup restoration; do not
manually remove Flyway history or assume old code provides equivalent enforcement.
A database behind V11 also requires its existing pending migrations before V12.

## API/client changes

- Work list selectors: `assignedToMe`, `unassigned`.
- Bug selectors: `assignedToMe`, `reportedByMe`, `verificationAssignedToMe`, `triageQueue`.
- `GET /projects/{projectId}/work-summary/me`: actor-bound summary plus explicit
  project-wide coordination counts, without accepting an arbitrary user ID.
- Creation of a disabled type: HTTP 409 `PROJECT_WORK_TYPE_DISABLED`.
- Generic BUG creation/update/assignment must use specialized Bugs operations instead.
- Delivery HTTP responses return `publicationStatus=UNPUBLISHED` with null metrics;
  clients must handle nulls and must not derive unpublished internal aggregates.
- `VERIFY_DESIGNATED_BUG` is an eligible capability hint, never proof of designation.
  The designated independent verifier and current Bug state are rechecked by M3.
- MEMBER preferences resolve against current responsibility/configuration; explicit
  saved choices are honored where available and fall back to Planning otherwise.

## Frontend / branch reconciliation

`front-end-setup` (0461af7) and `feature/work-items-frontend` (001593c) are ancestors of
the baseline main. Their existing UI/API work is retained. The local integration also
includes the API-backed fixes from `fix/frontend-demo-integration` (519e6fb).
The unique `feature/project-creation-flow-fix` commit 2461f53 changes wizard model
names/namespaces (EmployeeId to UserId) and sample wording; it was reviewed without
merging/cherry-picking. Current models bind consistently, validate responsibilities,
exclude duplicate participants and persist through actual APIs. No functional fix
was found missing; the alternative naming is a frontend-owner review preference.
No sample in-memory service is registered by the running frontend.

Current navigation uses one Projects chooser, role-specific entry, a compact project
context, and Planning-local List/Board tabs and creation menu. Viewers receive only
client-safe publication surfaces. No profile switching or impersonation exists.

## Verification without touching development data

Backend: `cd backend && ./mvnw --batch-mode verify` with TEST_DB_URL, TEST_DB_USER,
TEST_DB_PASSWORD pointing ONLY to disposable PostgreSQL 17 and a test-only JWT_SECRET.
Tests use mocked email; never supply live SMTP credentials. Existing manual SMTP
verification remains explicitly opt-in and is not part of normal verification.

Frontend checks (from repository root):

```sh
dotnet run --project frontend.DemoTests/DemoTests.csproj -c Release
dotnet publish frontend/Worksync.Frontend.csproj -c Release
```

Browser tests require Playwright installed in a separate dependency directory, Chrome
(or the configured browser executable), Docker and a runtime image built from the
verified backend JAR. Set WORKSYNC_BROWSER_DEPS, WORKSYNC_CHROME and
WORKSYNC_BACKEND_IMAGE; run `node frontend.Tests/browser/demo-integration.mjs --publish-root
<release-publish-wwwroot>`. That runner creates its own uniquely named disposable
PostgreSQL/backend and synthetic fixtures; never point it at development/production.
Some test-only status fixtures are seeded inside its disposable container; Admin
approval and permission flows are exercised through actual UI/API calls.

`workspace-ui-review.mjs` additionally accepts private WORKSYNC_UI_FIXTURE_DIR,
WORKSYNC_UI_REPORT_DIR and a local WORKSYNC_UI_BASE_URL for retained isolated fixtures.
It reads generated accounts/results locally; no credentials belong in Git. It covers
all six roles, pending/no-project states, unique destinations, management controls and
mobile overflow. An isolated origin must be explicitly allowed by the isolated backend.

## Remaining limitations / coordination

- Membership role reduction/removal requires a shared Work Items impact protocol.
- Direct TASK parent EPIC is unsupported. RELATES_TO is an association, not hierarchy.
- Viewer publication remains unimplemented and fails closed.
- Priority filtering, advanced sorting/grouping and due-date behavior are not invented
  by the UI; unsupported saved preferences are disclosed as unapplied.
- Existing Auth-owned DELETE CORS support is a separate review item.
- V7 global lifecycle serialization may need a separate throughput review.
- Detailed wizard visual refinement and parent lookup batching remain follow-ups.
- Local private handover reports, credentials and database exports are deliberately
  excluded. Review changes by the four commit groups and the shared API contracts.
