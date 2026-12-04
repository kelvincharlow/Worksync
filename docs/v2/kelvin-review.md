# Kelvin — Projects V2 review package

> Historical milestone package. See [latest integration review](latest-integration-review.md) for the consolidated 4 December 2026 scope, current policy and review gates. Earlier test totals below describe their original runs.
Status: implemented locally and combined-verification complete on 3 December 2026. Not committed, merged or deployed. Baseline: origin/main `4d0a0748fa6942608157b85a5bad7db20727ff8a`. Integration branch: `integration/v2-frontend-projects`.

## Implemented scope for Kelvin's review

- Persist `SIMPLE_TASKING` for existing and new Projects. `AGILE_PLANNING` is recognized but unavailable and rejected with a safe 400. Methodology is optional on creation (omitted defaults to Simple Tasking), strict when supplied, and create-time/read-only.
- Preserve all eight existing create fields and strict validation. Include persisted methodology only in authorized internal ProjectResponse, never Viewer-safe summaries.
- TASK and BUG are mandatory. EPIC and STORY remain optional. Explicit work-type PATCH must include both core types; omitted types/views preserve stored values. Invalid core-removing requests are rejected rather than silently corrected.
- V13 was explicitly reserved for Kelvin before implementation. `V13__add_project_methodology_and_backfill_core_work_types.sql` is additive; V1–V12 remain unchanged. Backfill only missing TASK/BUG pairs and default methodology, including archived projects without changing archive status.
- Preserve ownership, memberships, views, optional structures, milestones, users, assignments, Work Items, Bugs and history. Configuration settings do not grant role/responsibility permissions.
- Preserve fresh PROJECT_CREATE authorization, lifecycle → Project locking, current ACTIVE checks and Owner/MANAGER invariants. Member configuration reads remain supported; modification stays Owner/MANAGER-only. ADMIN does not imply project access or creation permission.

## Verification and approvals

Combined verification: 1,059 backend tests passed, zero failures/errors/skips. This includes 593 Projects and 227 Users tests. Fresh and populated V12→V13 migration tests also passed in an explicit two-test rerun. OpenAPI 3.0.3, 526 references, 60 unique operation IDs and parity with all 26 existing ProjectAction values passed.

The six earlier Work Items fixture errors were corrected through the explicitly authorized test-only compatibility patch. All 16 cases in ConfigurationWorkQueuesIntegrationTests pass. Phoebe must review that exact diff before it merges; her production implementation is unchanged.

Kelvin's PR review of Projects/V13/contracts and Phoebe's test-only review remain required. Recheck origin/main and migration allocation before any future merge. The successful local verification does not authorize publication, database activation or deployment.

## Rollout dependency

V2 frontend creation sends methodology and requires this backend contract. Older clients may omit methodology but may no longer disable TASK/BUG. Quiesce older configuration writers before a separately approved V13 rollout, because old binaries can still remove core rows. Backend/contracts must precede frontend activation. Bug description/fixer changes remain deferred to Phoebe.
