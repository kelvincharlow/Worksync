# WorkSync authorization compatibility and cutover

Status: approved product direction; PROPOSED cross-module rollout mechanics. No migration or behavior change has occurred.

## Existing behavior to preserve

| Category | Compatibility baseline |
|---|---|
| Owner | Protected designation with MANAGER membership; archive independent of PROJECT_CREATE |
| Manager | Existing planning/assignment/project-management defaults, not implicit permission administration |
| Technical Lead | Existing planning/assignment/Bug defaults without project-governance elevation |
| Developer | Assigned execution; no official Task creation/assignment by default |
| QA Tester | Testing/reporting/designated verification; no ordinary work creation |
| Viewer | Safe projections and unpublished-data exclusion regardless of bundles |
| Admin | System governance, not automatic private work access |
| Creator | Attribution separate from permanent membership/Owner |
| Operator | Temporary pending authority, default bounded Manager appointment, no self-promotion |

Current code entry points: `ProjectService`, `Project`, `ProjectCapabilities`, `DefaultProjectAccessService`, `ProjectTeamService`, `ProjectMembershipService`, `ProjectOwnershipService`; frontend `NewProject.razor.cs`, `ProjectSetupState`, `ProjectWorkspaceContextLoader`, `ProjectNavigation`. Work Items/Bugs contextual checks remain authoritative in their owning services.

## Deliberately superseded behavior

- Creator no longer automatically becomes Owner/MANAGER.
- Creation persists at Step 1, not Step 3, and returns pending receipt rather than Owner workspace response.
- Owner transfer becomes Admin-only; old Owner-capable route/action cannot remain a bypass.
- Operator Manager appointment needs no per-appointment Owner approval; Admin can restrict it.
- Operator activation needs validation, not another Owner approval.
- No Team scope or replacement custom-role hierarchy.

These changes require coordinated backend/frontend cutover; they are not transparent compatibility promises to old clients.

## Database/lifecycle strategy

Preserve applied migrations and all existing active/archived projects, Owners, memberships, views, work/history and preferences. No automatic ACTIVE-to-PENDING conversion.

Additive constraint evolution: nullable owner for pending or cancelled-before-appointment; Owner required for ACTIVE/ARCHIVED; retain deferred Owner/MANAGER composite FK. Audit owner dereferences, joins, queries and response schemas. Pending Owner appointment creates/validates permanent MANAGER membership atomically.

Normal mutation guards positively require ACTIVE. Pending endpoints allow only setup/governance; cancelled has no normal workspace; archived retains authorized historical reads. All list/count/summary/query paths must apply explicit lifecycle visibility, not just mutation guards.

Methodology is confirmed/persisted under controlled pending setup and read-only after activation; SIMPLE_TASKING only. Defaults do not prove a completed step.

## Rollout sequence

1. Reserve migrations and preserve source; freeze module contracts.
2. Add authorization storage/defaults and implement evaluator in current-behavior compatibility mode. Test parity before configuration administration is exposed.
3. Route backend enforcement and capability responses through evaluator, keeping module record constraints.
4. Release lifecycle-compatible readers/writers before enabling ownerless/pending creation. Old enum/Owner assumptions cannot safely coexist with new rows.
5. Add server setup/grants and migrate legacy authorization metadata without discarding old grants. Admin explicitly configures duration/extent; communicate unconfigured status and avoid surprise lockout through planned activation.
6. Coordinate new POST /projects and Admin ownership APIs with updated frontend. Do not create new pending rows while old writers still serve traffic.
7. Enable reviewed profile/bundle administration and verify current ceilings, scoped queries and revocation.
8. Remove obsolete compatibility paths after combined verification.

No production rollout is authorized. Application rollback after new lifecycle rows exist must use a compatible build; simply deploying an old binary is unsafe. Rehearse backup/restore on disposable infrastructure before eventual rollout. Never delete Flyway history or use clean/repair/baseline to force compatibility.

## Checkpoints and user experience

Browser checkpoints are hints only. Preserve known project IDs and reload authoritative server data; never re-create an existing project automatically. Existing ACTIVE projects with incomplete browser setup are not inferred to be pending. Exceptional reconciliation is explicit and audited.

A limited creator stops after Basics. A setup operator may have no permanent membership. Activation expires temporary access atomically; route to surviving authorized access or a completion page, not automatically Owner overview. Revoked operators cannot resume with an old browser state.

## Impact and policy updates

Versioned organization defaults have explicit inheritance/override. Current ceilings always apply, including to older definitions. Profiles affect current assignees; supplemental bundles affect their members only. Operational-impact previews protect ordinary reductions. Emergency account/Admin revocation takes effect without waiting for reassignment; work and history remain intact and unresolved assignments are surfaced.

No permission caches initially. Frontend refresh/invalidation improves UX but backend current-state checks remain mandatory. Audit retention duration is a pre-production gate; no cleanup job is implied.

## Current P1 coordination status

The user confirmed contributor agreement and authorized P1 only. See the [recorded P1 compatibility contract](authorization-responsibilities-and-gates.md#p0-closure-and-p1-coordination-record--16-december-2026). It supersedes the earlier P0-only gate wording for migration-free P1 work. Migration reservations remain unconfirmed; future schema changes and later API/lifecycle cutovers remain gated. No future operation is enabled by this record.

## P2 coordination — 16 December 2026

User confirmation: Phoebe agreed to reserve **V16 for Kelvin P2 authorization**. V16 is RESERVED exclusively for this phase. V17 and V18 remain UNRESERVED. P1 acceptance is approved. P2 is authorized; P3–P7, lifecycle/ownership cutover and wizard changes remain prohibited. Existing lifecycle-to-Project lock ordering applies.

## P3 coordination — current

User-provided confirmation: Phoebe explicitly confirmed Flyway **V17 is available and reserved for Kelvin's P3 lifecycle migration**. V17 is reserved exclusively for the approved project lifecycle and ownership changes; V18 remains UNRESERVED. P3 is authorized within its approved scope. Preserve the Users lifecycle → Project → membership/work-record lock order. P4–P7, setup wizard, creation authorization flow and Setup Operator delegation remain out of scope.

## P4 coordination — 16 December 2026

User-provided confirmation: Phoebe confirmed Flyway **V18 is reserved for Kelvin's P4 project creation authorization and server-owned setup work**. V18 is RESERVED exclusively for P4. Kelvin authorized implementation against the baseline in [P4 creation and setup API contract](p4-creation-setup-api-contract.md). This does not claim Phoebe or frontend approval; provide complete change/handoff reports. Preserve P1–P3 authorization and lifecycle guarantees. P5–P7, wizard redesign, commit, push and deployment remain unauthorized.
