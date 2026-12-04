# V2 Projects backend preparation and implementation record

> Historical milestone package. See [latest integration review](latest-integration-review.md) for the consolidated 4 December 2026 scope, current policy and review gates. Earlier test totals below describe their original runs.
Baseline: origin/main 4d0a0748fa6942608157b85a5bad7db20727ff8a.
Branch: feature/v2-projects-core-policy; worktree: worksync-v2-projects.
Status: V13 was subsequently explicitly reserved by the user for Kelvin. The approved policy is implemented locally on this branch; no merge/deployment is implied. The preparation decisions below record the original scope.

## Implemented API delta for review

POST /api/v1/projects retains the eight fields name, description, requirements, scope, deliverables, successCriteria, startDate and dueDate. Add optional `methodology`, a strict JSON string. Missing methodology defaults to SIMPLE_TASKING for existing clients. Explicit null, non-string, unknown and AGILE_PLANNING values return sanitized 400 INVALID_PROJECT_REQUEST. SIMPLE_TASKING is accepted. Unknown request properties remain rejected; preserve current string/date validation, fresh PROJECT_CREATE authorization and principal-only creator identity. Success remains 201 ProjectResponse.

Add `methodology: SIMPLE_TASKING` to internal ProjectResponse, including creation, internal details/update, ownership transfer and archive responses using that DTO. Do not add it to strict Viewer responses or change ProjectSummaryResponse. No new endpoint or new role/action is necessary. methodology is create-time/read-only: ordinary PATCH /projects/{id} and configuration PATCH must reject attempts to write it.

GET /projects/{id}/configuration and the configuration inside internal /permissions/me retain their existing enabledViews/enabledWorkTypes shape. ProjectResponse provides authoritative methodology for wizard recovery; do not duplicate methodology into unrelated schemas unnecessarily.

PATCH /projects/{id}/configuration:
- omitted enabledWorkTypes: preserve stored types;
- supplied enabledWorkTypes: must include TASK and BUG; may additionally include EPIC/STORY;
- [] or missing either core type: 400 INVALID_PROJECT_REQUEST, no persisted changes;
- duplicates/null collections/null elements/unknown values/incorrect JSON types/unknown properties/{}: retain safe 400 validation;
- omitted enabledViews: preserve views; [] clears optional views; LIST/BOARD remain the supported values;
- existing ACTIVE Owner/MANAGER authorization and archived 409 PROJECT_ARCHIVED remain; internal Member reads remain unchanged and Viewer stays denied.

Example valid patch: {"enabledWorkTypes":["TASK","BUG","STORY"]}. It must not alter enabled views. A views-only patch remains supported.

## Approved implementation boundaries

Projects: Project.java; new ProjectMethodology.java; CreateProjectRequest.java and local strict parsing if required; ProjectResponse.java; UpdateProjectConfigurationRequest.java; ProjectService.java; ProjectConfigurationService.java; relevant tests. Review ProjectCapabilities/ProjectPermissionsResponse only as needed to prove consistent actions; no authority broadening. Do not change Users V7, Auth, Notifications or Work Items production code. The authorized Work Items test-only exception is documented below. Update docs/openapi.yaml and docs/api-contract.md only once the shared delta is accepted.

Project constructor defaults SIMPLE_TASKING and TASK/BUG. Model configuration mutation validates a supplied set before clearing collections, so non-HTTP service calls cannot remove core types. Omitted arrays remain untouched. Keep writable READ_COMMITTED and lifecycle -> Project ordering; project creation retains requirePermissionForWrite before Projects inserts/locks and atomic Owner/MANAGER membership.

## Approved additive migration — implemented locally

Approved V13__add_project_methodology_and_backfill_core_work_types.sql; allocation explicitly confirmed before implementation.
- Add projects.methodology VARCHAR(32) NOT NULL DEFAULT 'SIMPLE_TASKING', with a CHECK allowing supported SIMPLE_TASKING only. AGILE activation needs a future reviewed migration and capability implementation.
- Insert only missing TASK and BUG pairs using ON CONFLICT DO NOTHING.
- Include archived projects as approved, without changing status, ownership, timestamps, optional EPIC/STORY rows or enabled views.
- Do not alter V1–V12; do not rewrite Flyway history or use clean/repair/baseline/out-of-order.

Existing empty/partial configurations gain missing core rows. Complete configurations remain unchanged. Intentionally disabled core types become enabled under the approved V2 product policy. Existing assignments, users, memberships, milestones, work and history remain unchanged. This is a configuration compatibility change, not authorization or a data reconstruction process.

The core-row invariant is enforced by controlled application writes plus backfill. Existing per-row CHECKs cannot enforce the existence of both child rows for every project. No new trigger protocol is proposed in this phase.

## Test plan and implementation scope

1. Extend ProjectCreationIntegrationTests: legacy eight-field body; explicit SIMPLE_TASKING; explicit null/non-string/unknown/AGILE rejection; no Project or membership insertion after invalid requests; current PROJECT_CREATE denial/revocation/concurrency/rollback regressions unchanged.
2. Extend ProjectConfigurationIntegrationTests: required core set, either missing core, empty/null/duplicate/unknown values; views-only updates; types-only preserve views; optional enable/disable; malformed requests do not change types/views; Owner/Manager versus Member/Viewer/outsider/inactive authorization; archived reads and 409 mutations; locked concurrent updates.
3. Extend ProjectPermissionIntegrationTests: TASK creation and Bug reporting still follow role/responsibility; optional actions follow persisted EPIC/STORY; archived response read-only; Viewer shape unchanged; consistent response methodology and persisted configuration across creation/details/permissions.
4. Add methodology/core policy unit tests for direct Project mutation and response mapping. Do not weaken existing tests expecting old empty-type configuration; update policy-specific expectations intentionally and keep negative cases.
5. Add a populated V12->reserved-version migration integration fixture: ACTIVE/ARCHIVED projects with empty, partial and full type sets and varied views; populated users/owners/memberships/milestones/Work Items/Bug history/preferences. Compare original columns/records, allowing only new methodology, missing core pairs and new Flyway entry. Preserve original project timestamps. Verify existing checksums and no duplicate types.

## Disposable PostgreSQL rehearsal procedure

Verification uses a uniquely named PostgreSQL 17 container, dedicated volume/network and loopback-only unused port (or no host port). Never reuse development/production credentials or database URLs. Build schema through V12 with synthetic fixtures, record counts/fingerprints and expected missing pairs, then start the new backend against that copy only. Block external network access and point SMTP to unreachable loopback; mock mail in automated tests. Require successful Flyway upgrade and Hibernate ddl-auto=validate. Inspect all migration checksums/success flags, new methodology and exact core insertion delta. Record failures without repair/clean/baseline. Do not import production accounts or data.

Then run focused Users/Projects tests, the full Maven verification and schema/reference checks using isolated test environment variables. Test normal legacy frontend API payload compatibility separately from the new methodology field. Actual verification results are recorded below after the local implementation.

## Frontend dependency and rollout notes

The preserved V2 frontend foundation can continue using current membership APIs, /permissions/me, project list/details, actor-bound TASK queries, All Project Work/My Work and List/Board, existing transitions and specialized Bugs APIs. No fake response or new endpoint is needed for these.

Backend-dependent: Step 2 sends methodology and recovers it from ProjectResponse; Step 3 core controls; Step 6 List/Board selection; Project Configuration core policy; corresponding API models and checkpoint mapping. Preserve eight fields and real project ID. Legacy visual-board selection is presentation metadata, not an Agile methodology; migrate checkpoints carefully and retain actual persisted views.

Older frontend clients can still create projects with omitted methodology. Their attempts to disable TASK/BUG will now return 400; coordinate the UI release and explain this intentional validation change. Do not send the new methodology property to an older backend that rejects unknown request fields. No server draft/finish endpoint is introduced.

Bug description/fixer changes remain in Phoebe's separate review gate. Keep original report text on partial edits/fix submission, explicit-null semantics and existing history-backed fix notes subject to agreement; enforce ACTIVE same-project executable fixer roles without changing reporter/fixer equality, independent verification, Epic/Story assignment rules or task transitions. No M3 production code is modified here.

## Required gates

1. Completed: V13 allocation explicitly confirmed by the user.
2. Completed: exact Projects methodology contract and explicit-null rejection approved by the user.
3. Frontend developer reviews API/checkpoint compatibility and coordinated core-policy rollout.
4. Phoebe reviews the implemented test-only compatibility diff before merge.
5. Phoebe separately accepts description preservation and fixer eligibility before any production behavior changes.

Implementation is local following explicit Projects approval. Phoebe behavior changes remain gated. Only disposable databases may be migrated for verification; no commit, push, merge, development/production migration or deployment is authorized.

## Rollout compatibility note

V13's DDL is additive, but mandatory core presence relies on the upgraded application write policy. Old backend instances can still remove core rows after the backfill. Pause/quiesce old configuration writers before V13 and keep them paused until all writers run the reviewed policy. An application rollback reads the added column safely but loses core-write enforcement; it does not undo the backfill. No rollout or database change outside disposable verification has been authorized here.

## Current combined verification — supersedes the initial fixture-error report

Verified 3 December 2026 on `integration/v2-frontend-projects`, based on unchanged origin/main `4d0a0748fa6942608157b85a5bad7db20727ff8a`.

- `./mvnw --batch-mode verify`: 1,059 passed, zero failures/errors/skips. This includes 593 Projects, 227 Users and 112 Work Items tests.
- `./mvnw --batch-mode -Dtest=ProjectCorePolicyMigrationIntegrationTests verify`: two passed in an explicit rerun, already included in the full-suite count.
- Fresh Flyway through V13 and Hibernate schema validation passed. The populated V12→V13 fixture preserved original table fingerprints, migration checksums, views, ownership, memberships, preferences, milestones, assigned Tasks, Bugs, links, verification and history. Six missing core pairs were added (10 → 16); three archived statuses and existing optional types remained intact.
- OpenAPI 3.0.3, 526 references, 60 unique operation IDs and parity with 26 existing ProjectAction values passed. V1–V12 migration bytes and unrelated production modules remain unchanged.
- Frontend integration is now implemented and verified against these contracts: 174 assertions and 109 browser checks (104 existing scenarios plus five additional authenticated role checks), Release build/publish and git diff --check passed.
- All 65 original frontend and 16 Projects/test/contract source files were fingerprinted/backed up and copied into a separate integration worktree. Original worktrees, private backups and normal services/databases remain unchanged.

### Work Items test-only compatibility — implemented, approval still required

The initial implementation had six fixture errors because ConfigurationWorkQueuesIntegrationTests attempted to disable mandatory TASK/BUG. After explicit test-only authorization, that file was updated without changing Work Items production code:

- EPIC/STORY test optional disabling and continued access to existing records; TASK disabling asserts safe 400 while authorized creation remains possible.
- BUG disabling asserts safe 400 while specialized reporting and existing evidence remain covered; generic BUG creation remains rejected.
- Existing completion coverage uses disabled optional STORY.
- Configuration-versus-creation races use optional EPIC removal. Both workers terminate before fixture deletion, including failure cleanup.
- Missing TASK, missing BUG and empty supplied types preserve stored configuration on rejection.

All 16 cases now pass. The initial 1,050-pass/six-error state is historical, not the current result. Phoebe must review this exact test-only diff before merge; that review is not inferred from the successful tests. Description/fixer production corrections remain deferred. No test was skipped, disabled or weakened.

Kelvin's Projects/V13/contract review and the frontend developer's screen/workflow review are still required. Recheck latest main and migration allocation before future merges. Nothing in this record authorizes a commit, publication, database change or deployment.
