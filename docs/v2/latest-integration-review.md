# Current local integration review — 7 December 2026

Branch: `integration/v2-latest`. Base: `f4fb9d4` (the merge of PR #34).
PR #34 contains the earlier V13 core-policy/workspace integration. The changes below
are the subsequent work prepared for review; publication does not authorize a merge or deployment.
Older module review documents describe their dated milestones, not the current total scope.

## Kelvin: Projects

- Internal `GET /projects/{projectId}/overview` aggregates authorized project details,
  milestones and the Work Items-owned summary. Viewers cannot read this internal response.
- Membership PATCH/DELETE recheck the actor and target, preserve Owner/MANAGER invariants,
  reject archived mutations and use the Work Items-owned unresolved-reference assessment.
  Only the Owner administers Managers; additional Managers administer ordinary participants.
- Current membership authorization uses an authoritative database projection even when a
  stale membership entity exists in the caller's persistence context.
- Admin project directory is metadata-only, requires current ACTIVE ADMIN status and does
  not grant access to private workspaces, internal briefs or work records.
- MEMBER-only preferences add personal card palettes and density; current principal and
  project determine ownership. Owners, Managers and Viewers do not receive these preferences.
- V14 adds appearance columns with DEFAULT/COMPACT defaults. V15 adds PLAIN to the palette
  constraint without rewriting saved preferences. Existing V1–V13 migrations are untouched.
  Users, ownership, membership, work, Bug history and existing preferences are preserved.
- No Users or Notifications production implementation is changed in this update.

## Phoebe: Work Items / Authentication review

- Approved parent-change PATCH permits Owner/Manager/Technical Lead to change or clear
  Story/Task parents, with same-project hierarchy validation and lifecycle → Project locks.
  Cached ancestors are refreshed before validation. Existing status/assignment rules remain.
- Work Items-owned membership impact assessment protects unresolved assignments and verifier
  responsibilities while allowing historical references and completed work to remain intact.
- Browser CORS permits DELETE for the existing authorized removal APIs; origins, credentials,
  authentication and endpoint authorization are unchanged.
- No new Bug lifecycle, description-preservation policy or fixer-eligibility policy is introduced.

## Frontend review

- Six-step wizard, authoritative recovery and account-bound checkpoint retain saved IDs and
  prevent duplicate projects. TASK/BUG remain core; optional structures and Views persist.
- Planning uses compact hierarchy summaries and explicit Open entry. Details show the real
  Epic → Story → Task chain; independent old links remain separately identified.
- Structured subtasks have titles/descriptions. Parent changes call the approved backend API.
- Views monitors Tasks; My Assigned Tasks is current-assignee scoped. Specialized Bugs retain
  reporting, triage, fixing and independent-verifier flows and role-filtered queues.
- Team & Access uses edit dialogs and removal confirmations with refreshed permissions.
- Real project progress, safe team initials, compact cards/list, role-specific overviews,
  configuration, settings, Milestones and Admin pages share the refined layouts.
- Milestone countdowns use date-only calendar differences; they do not invent completion
  percentages. Achieved milestones remain complete and Viewers see no internal milestones.
- Bug Details follows report → role-specific next step → collapsed history. Fix evidence
  precedes verification. Mobile moves people/details before actions; desktop uses a side panel.
- Personal appearance changes presentation only, preserves existing saved workspace choices,
  and never grants permissions or activates unavailable functionality.

## Verification

Final published-app browser verification: **265 scenarios passed** across acceptance (93), configuration (17), wizard (17), launcher (30), assigned Tasks (30), Task/QA testing (27) and workflow refinement (51). The workflow suite now asserts compact Planning summaries through the real Open/detail hierarchy journey and distinguishes QA’s completed-Task count from Bug Views queries. No assertions were skipped and no production behavior was changed to accommodate tests.
The full Maven suite passed 1,225 tests with zero failures, errors or skips against disposable
PostgreSQL 17 with max_connections=100. Fresh/populated migration checks and Hibernate validation
passed. Frontend assertions: 253 passed; Release build/publish passed.
OpenAPI 3.0.3 validation: 547 references, 63 unique operation IDs and 30 matching ProjectAction
values across Java, C# and OpenAPI. Browser tests use generated accounts and disposable databases.
Normal development services and databases are not changed by publication verification.

## Review and rollout boundaries

Kelvin reviews Projects, migrations and contracts. Phoebe reviews the Work Items parent and
membership-impact boundary plus Auth CORS compatibility. The frontend developer reviews screens,
recovery, accessibility and responsive flows. No impersonation or fake application data is added.
Milestone/work-item persistence, Agile, Suggest Task and additional Viewer publication remain deferred.

Before rollout, verify migration allocation/checksums, take and restore-test a current database
backup, rehearse V14/V15 and deploy compatible backend contracts before the frontend. V14/V15 DDL
requires short table locks. Never repair/delete Flyway history to roll back an application.
The existing branch-only Vercel guard remains false for `integration/v2-latest`; no deployment
settings or workflows are changed. Historical branches, worktrees and private backups are retained.
