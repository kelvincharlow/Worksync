# WorkSync authorization architecture — P0 readiness

Status: P0 documentation completed; P1–P7 NOT started or authorized by this document.
Verified: 16 December 2026 (Africa/Nairobi).

## Authority and scope

The approved WorkSync Architecture Specification v1.0, D01–D19, and the subsequently accepted policy recommendations govern this package. Technical contracts marked PROPOSED require contributor review; this package does not claim that they are implemented or jointly approved.

This is one organization with isolated projects. Preserve MANAGER, MEMBER with exactly one TECHNICAL_LEAD/DEVELOPER/QA_TESTER responsibility, and VIEWER. Owner is a protected designation; supplemental bundles do not replace membership categories.

## Verified repository baseline

- Branch: `fix/main-work-lists-and-member-selection`.
- HEAD and freshly fetched `origin/main`: `54b4029d819d47dfb034ea854d551649a229bded`.
- `HEAD...origin/main`: zero commits on either side.
- Safe `git fetch origin` completed. No merge, rebase, reset, branch switch, push or prune was performed.
- Fetch exposed `feature/notification`, `feature/richeditor`, and `fix/reportbug`; these are not authorization to integrate them.
- The pre-existing 13 modified files remain separate from these five documentation additions. Nothing was staged.

## Source preservation

P0 preservation inspected 10 worktrees and retained all original branches, stashes and backup refs. A private backup outside the repository contains a verified Git bundle, refs/worktree inventory, HEAD/index/worktree patches, source archives and SHA-256 manifests. It covers 348 file snapshots across worktrees, including non-ignored untracked source. Ignored runtime/environment/build artifacts were not copied or removed.

Private backup: `/Users/macbook/Desktop/Worksync/.local-runtime/private-backups/architecture-p0-20261216-102318`.

Manifest SHA-256: `6b4f7f3f9a17492587dddd977b5c11e21694eca9b8683043ebe3f2afb250a9ca`.

Do not commit backup contents, credentials, runtime databases or private test evidence. No original worktree was cleaned or discarded.

## Migration availability versus reservation

Current worktree and fetched main contain V1 and V3–V15; V2 is absent. No duplicate versions were found in inspected local branches/fetched origin refs. V16 and later were absent. Shared migration versions in fetched origin refs had no filename/blob differences from main. Existing working-tree migrations are unchanged.

| Candidate only | Proposed purpose | Reservation |
|---|---|---|
| V16 | Authorization storage, compatibility profiles, ceilings, bundles/delegation and audit | RESERVED for P2 |
| V17 | Project lifecycle and nullable-Owner constraints | RESERVED for P3 |
| V18 | Structured creation authorizations and idempotency receipts | RESERVED for Kelvin P4 |

Availability does not cover unpublished contributor work. Kelvin and Phoebe must record allocations before migration creation. Recheck remote refs and working trees immediately before implementation. Preserve all applied V1–V15 migrations; do not fill the V2 gap.

## Approved decisions reconciliation

| Decision | Required implementation boundary |
|---|---|
| D01 | Creator, Owner, operator and permanent membership remain separate |
| D02 | One current operator; Owner reassignment by default, Admin restrictions/override; progress retained and audited |
| D03 | Six steps retained; Limited stops after Step 1; Full creator is designated operator |
| D04 | Step 1 persists PENDING_SETUP and authoritative server state |
| D05 | Operator adds eligible ordinary participants without repeated approvals |
| D06 | Activation/cancellation terminates temporary rights, not explicit permanent access |
| D07 | Operator activates after backend validation; no Owner approval gate |
| D08 | One-time/ongoing plus Full/Limited; atomic consumption and idempotent creation |
| D09 | One organization, isolated projects; no Team scope or tenancy system |
| D10 | Admin-only Owner appointment; pending may be ownerless; activation requires Owner/MANAGER integrity |
| D11 | Viewer classification overrides configured internal grants |
| D12 | Admin-only ownership transfer; protected Owner archive and limited audited Admin override |
| D13 | Setup Manager appointment allowed by default; Admin may restrict; no self-promotion |
| D14 | Retain legacy grants; Admin explicitly configures duration/extent before redesigned creation |
| D15 | Keep categories/responsibilities and only meaningful Own/Assigned/Project scopes |
| D16 | Disable suspends grants; retire prevents new assignments but preserves existing policy-bound assignments |
| D17 | Filtered append-only governance audit without secrets; retention duration required before production |
| D18 | Admin defaults/ceilings, bounded Owner profiles, explicitly delegated Manager administration |
| D19 | Narrow audited project-specific individual supplemental bundles |

Accepted additions: versioned defaults with explicit inheritance/overrides; live ceilings; dedicated reasoned Admin override; bounded Owner self-grants without self-expansion of administration; operator self-promotion evaluated by effective authority. Audit retention duration remains a production gate.

## Related contracts

- [Action and scope matrix](permission-action-scope-matrix.md)
- [Governance API proposals](governance-api-contracts.md)
- [Compatibility and cutover](authorization-compatibility-and-cutover.md)
- [Responsibilities and gates](authorization-responsibilities-and-gates.md)

## P1 decision

NO-GO until migration allocation, endpoint/action/context review, and cross-module transaction/cutover coordination are recorded. Documentation completion is not implementation authorization. No application behavior, permissions, schemas or databases were changed during P0.

## Current P1 coordination status

The user confirmed contributor agreement and authorized P1 only. See the [recorded P1 compatibility contract](authorization-responsibilities-and-gates.md#p0-closure-and-p1-coordination-record--16-december-2026). It supersedes the earlier P0-only gate wording for migration-free P1 work. Migration reservations remain unconfirmed; future schema changes and later API/lifecycle cutovers remain gated. No future operation is enabled by this record.

## P2 coordination — 16 December 2026

User confirmation: Phoebe agreed to reserve **V16 for Kelvin P2 authorization**. V16 is RESERVED exclusively for this phase. V17 and V18 remain UNRESERVED. P1 acceptance is approved. P2 is authorized; P3–P7, lifecycle/ownership cutover and wizard changes remain prohibited. Existing lifecycle-to-Project lock ordering applies.

## P3 coordination — current

User-provided confirmation: Phoebe explicitly confirmed Flyway **V17 is available and reserved for Kelvin's P3 lifecycle migration**. V17 is reserved exclusively for the approved project lifecycle and ownership changes. V18 remains UNRESERVED. P3 is authorized; P4–P7, the setup wizard, creation authorization flow, Setup Operator delegation, commit, push and deployment are not authorized.

## P4 coordination — 16 December 2026

User-provided confirmation: Phoebe confirmed Flyway **V18 is reserved for Kelvin's P4 project creation authorization and server-owned setup work**. V18 is RESERVED exclusively for P4. Kelvin authorized implementation against the baseline in [P4 creation and setup API contract](p4-creation-setup-api-contract.md). This does not claim personal approval by Phoebe or the frontend developer; provide complete affected-module and integration reports. P5–P7, wizard redesign, commit, push and deployment remain unauthorized.
