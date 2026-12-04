# Phoebe review package

> Historical milestone package. See [latest integration review](latest-integration-review.md) for the consolidated 4 December 2026 scope, current policy and review gates. Earlier test totals below describe their original runs.
Status: the V13 baseline test-only correction and the subsequently approved workflow authorization refinement are implemented locally on feature/v2-workitems-workflow. Phoebe's PR approval is still required. The production behavior proposals below are deferred and are not implemented by either V2 PR.

## Subsequently approved workflow refinement

Production changes are limited to WorkItemServiceImpl and WorkItemAssignmentService. TASK progress now requires the
current assignee after the existing lifecycle/Project lock, including Owner/Manager/Lead callers. Existing management
content-edit authority and valid transitions are preserved. New EPIC/STORY assignments are rejected; legacy assignment
rows are retained. No schema migration is added and no V1–V13 migration is edited. Ten new PostgreSQL-backed HTTP
policy scenarios, including a deterministic Project-lock/reassignment race, pass. Complete Maven verification: 1,069
passed, zero failures/errors/skips. Description-preservation and fixer-eligibility proposals below remain deferred;
Bug lifecycle and independent verification are unchanged.

## Test-only compatibility patch requiring Phoebe's review

File: `backend/src/test/java/com/eclectics/worksync/workitems/ConfigurationWorkQueuesIntegrationTests.java`.

- Keep the fixture helper exact; do not silently add TASK/BUG to invalid configurations.
- Use EPIC/STORY for optional-type disable/read/completion coverage. Assert safe 400 and unchanged configuration when TASK or BUG is removed, including an empty supplied work-type set.
- Preserve generic BUG rejection, specialized reporting, original evidence checks, queues, pagination, QA/Viewer authorization, archive and cross-project isolation coverage.
- Race optional EPIC removal with creation, keeping TASK/BUG enabled. Preserve lock/recheck and archive assertions.
- Await both test workers before fixture deletion; fail rather than clean up while transactions remain active.

All 16 cases passed within complete Maven verification: 1,059 passed, zero failures/errors/skips. The final diff matches the previously approved test-only patch. The original V13 baseline patch changed no production code; the subsequent approved production changes are identified above. No tests were skipped or disabled.

## Deferred production behavior proposals — not implemented

### Description contract proposal

Ordinary PATCH fields: omitted title/description/priority/status preserve stored values. Explicit null for these fields is rejected with safe 400; a description string replaces the description (empty string can clear text if Phoebe approves). This null/empty decision requires Phoebe's acceptance before changing DTO parsing. milestoneId/date behavior is out of scope: do not interpret dormant DTO fields as implemented functionality.

WorkItem.updateDetails currently sets description unconditionally. Title/priority-only ordinary updates and priority triage can erase it. submitFix replaces description with notes, and an existing unit test expects this replacement.

Proposed correction: preserve original Bug description/reproduction evidence; store fix summary/reference in existing FIX_SUBMITTED history, return description as original report, and render fix evidence from the history API. No migration is required for this approach. Update the existing replacement expectation intentionally, with module-owner approval. Do not reconstruct previously lost descriptions or rewrite history.

Acceptance: title-only/priority-only/status-only edits preserve description; explicit valid edit updates it; null rejection changes nothing; triage priority preserves original report; fix/reopen/re-fix preserve report and all fix events; rollback is atomic; no role/lifecycle broadening.

### Fixer eligibility proposal

Preserve existing HTTP 400 INVALID_ASSIGNEE handling for invalid targets; do not silently change status codes.

Assignment must target current ACTIVE same-project MANAGER, or MEMBER with TECHNICAL_LEAD/DEVELOPER responsibility, different from designated verifier. Recheck after existing lifecycle/Project locks; specialized M3 validation, no blanket change to Projects.requireAssignableMember.

Current mismatch: backend generic target eligibility admits QA but start/submit require UPDATE_ASSIGNED_WORK; frontend already excludes QA from fixer picker. New assignments should use executable eligibility. Existing QA/ineligible fixer rows must be reported for operator review, never silently reassigned/deleted.

Acceptance: eligible Manager/Lead/Developer start and submit only their designated fixes; QA/Viewer/inactive/outsider fixer assignment rejected safely; verifier/fixer separation retained; concurrent account/archive checks; rejected assignment leaves item/details/history intact.

Preserve reporter==fixer policy (no new prohibition), Lead-to-QA designation, Manager fallback, independent designated verification, existing transitions and Epic/Story assignee rules. Task assignee eligibility versus QA progress is a separate decision, not silently tightened here.

Files: WorkItem.java, UpdateWorkItemRequest, WorkItemServiceImpl, BugTriageService, BugService, service/entity/PostgreSQL tests. Auth only receives compatibility regression tasks; no speculative Auth changes.


The earlier backend PR inventory predates this refinement; it must be refreshed to include the two identified Work Items service changes and the new workflow-policy integration test. Description-preservation and executable-fixer changes require separate Phoebe agreement, implementation and regressions. The frontend displays existing history evidence without claiming those backend corrections have landed.


## Additional approved official Task planning policy

Phoebe approval confirmed by Kelvin in this session. Owner/Manager/Technical Lead create and assign official Tasks/subtasks; Developer creation returns 403, including omitted/self/other assignee payloads. UPDATE_ASSIGNED_WORK remains available to Developers but record authority is current assignee only, including legacy creator records. Specialized Bug services, fixer eligibility, independent verification and descriptions are unchanged. No migration or record rewriting. Review DefaultProjectAccessService, ProjectCapabilities, WorkItemServiceImpl and the matching HTTP/unit/queue compatibility tests.
