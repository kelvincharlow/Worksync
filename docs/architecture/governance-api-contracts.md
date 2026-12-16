# WorkSync governance API contracts

Status: Mixed. D01–D19 and accepted policy recommendations are approved. P4 routes, DTOs, errors, revision/idempotency and compatibility rules are approved as Kelvin's implementation baseline in [the P4 creation and setup API contract](p4-creation-setup-api-contract.md); this does not imply personal approval by Phoebe or the frontend developer. Other unimplemented API proposals remain subject to their own review and authorization.

Base path: `/api/v1`. All actor identities come from WorkSyncPrincipal. Canonical UUID validation, strict JSON types, unknown-field rejection, safe errors and current database authorization apply.

## Endpoint proposal

| Method and relative route | Contract / authorized actor |
|---|---|
| GET/POST /admin/users/{userId}/project-creation-authorizations | Admin list/issue: ONE_TIME or ONGOING, FULL_SETUP or LIMITED_CREATION |
| PATCH /admin/project-creation-authorizations/{authorizationId} | Admin prospective change/revocation, expected revision |
| POST /projects | Step 1 creates PENDING_SETUP; structured creation authority and Idempotency-Key required |
| GET /projects/{projectId}/setup | Restricted authoritative setup state for eligible operator/governance access |
| PATCH /projects/{projectId}/setup/basics | Pending basics and original field validation; expected revision |
| PATCH /projects/{projectId}/setup/methodology | SIMPLE_TASKING confirmation; AGILE_PLANNING unavailable |
| PATCH /projects/{projectId}/setup/configuration | Work types/views; TASK+BUG mandatory, optional EPIC/STORY, optional supported views |
| GET /projects/{projectId}/setup/eligible-users | Restricted current eligible active-user selection |
| POST /projects/{projectId}/setup/members | Allowed memberships/responsibilities/bundles; Manager appointment by default under D13; no operator self-promotion |
| PUT /projects/{projectId}/setup/operator | Owner by default unless Admin-only; Admin override; revision and eligible target |
| POST /projects/{projectId}/setup/activation | Current operator; backend validation and atomic temporary-right expiry |
| POST /projects/{projectId}/setup/cancellation | Owner/Admin; pending only; revoke temporary rights, retain records |
| PUT /admin/projects/{projectId}/owner | Admin-only appointment/transfer; eligible permanent Manager invariant |
| POST /admin/projects/{projectId}/archive-override | Active Administrator; ACTIVE project; allowed reason code/reference/justification; atomic append-only audit; no workspace access |
| PATCH /admin/projects/{projectId}/setup-policy | Admin restrictions, reassignment policy and operator revocation |
| GET /projects/{projectId}/permission-profiles | Authorized role/responsibility profile inspection |
| PUT /projects/{projectId}/permission-profiles/{profileKey} | Owner or explicitly delegated Manager; revision-checked profile replacement |
| GET/POST /projects/{projectId}/permission-bundles | Authorized list/create bounded supplemental bundles |
| GET/PATCH /projects/{projectId}/permission-bundles/{bundleId} | Definition/lifecycle read/change; expected revision |
| PUT/DELETE /projects/{projectId}/members/{userId}/permission-bundles/{bundleId} | Authorized assignment/revocation within grant/manage envelope |
| GET /projects/{projectId}/permissions/me | Existing endpoint extended with scoped exercise and separate administration capabilities |
| GET /projects/{projectId}/governance-audit | Owner/other explicitly permitted internal actors; redacted project records |
| GET /admin/governance-audit | Current Admin governance audit; no implied private-work access |

Admin default/ceiling administration also needs a protected API surface. PROPOSED: GET/PUT `/admin/authorization/default-profiles/{profileKey}`, GET/PUT `/admin/authorization/delegation-ceiling`, and GET/PUT `/admin/projects/{projectId}/authorization-limits`. Review resource naming and organization-versus-project limit intersection before implementation. Do not expose these as ordinary project-distributable permissions.

Owner-delegated Manager administration needs explicit bounded assignment/revocation. PROPOSED: GET/PUT/DELETE `/projects/{projectId}/members/{userId}/permission-administration`. This is not implied by MANAGER membership; recursive delegation and self-envelope expansion are forbidden.

The existing Owner-authorized ownership-transfer operation must be removed/restricted at coordinated cutover, not retained as an alternate authorization path. Keep protected Owner archive; a separate Admin override contract requires a reason and audit, without workspace access.

## Request/response requirements

### Creation authority and receipt

Authorization includes target user, duration, extent, issuer, revision, revocation and successful consumption reference. Legacy records remain stored but unconfigured grants do not authorize redesigned creation.

POST /projects preserves all eight basics fields and strict validation. No creator-selectable Owner field. Full creator is explicitly designated operator through authorized policy; Limited creator stops at Step 1. Owner may be assigned later by Admin. Response: projectId, PENDING_SETUP, creation receipt, ownership/assignment status and permitted next action; never fabricated Owner permissions or private workspace payload.

Idempotency: scope keys to authenticated creator; persist normalized request fingerprint and result. Same key/equivalent request returns original result; different payload conflicts. Consumption, project, setup, receipt and audit commit atomically. Failed transaction does not consume; later cancellation does not automatically refund successful creation.

### Setup

Server state includes project status, ownership appointment status, operator assignment generation, setup revision, persisted values, validated completion and allowed setup actions. A browser step number is not completion proof. Limited creator receives only authorized receipt/status information, not unrestricted setup data. Operator/governance readers use restricted projections.

Reassignment preserves progress and invalidates prior temporary authority. A missing/revoked operator is represented explicitly as awaiting assignment, never two operators. Membership changes must remain eligible and project-bound. Activation is blocked until required ownership, basics, methodology confirmation, core work types and memberships are valid. Views remain optional.

### Profiles/bundles and capabilities

Grants contain action plus valid scope. Profiles state inheritance/override and version. Bundle lifecycle distinguishes enabled, disabled and retired. Assignment carries member/project identity and current eligibility. Protected categories cannot be retired.

Return exercise grants separately from grant/manage envelopes and policy revision. Keep existing action arrays as compatibility projections where safe. Viewer payload stays strict and never includes internal profiles, configuration or administration metadata.

## Concurrency and errors

PROPOSED revision mechanism: ETag/If-Match for mutable setup/profile/assignment resources; define token scope consistently. Activation/reassignment/cancellation must check the current setup revision under locks. Creation idempotency is separate.

- 201 new resource; 200 reads/updates and successful creation replay; 204 revocation where appropriate.
- 400 malformed/unsupported/unknown/null-invalid input.
- 403 insufficient authority for a disclosable resource; safe 404 for nondisclosable/unknown resources.
- 409 lifecycle, operational-impact or idempotency conflict.
- 412 stale revision; proposed 428 when a required precondition is absent.

Admin ownership responses are governance DTOs, not ProjectResponse. Strict body/field contracts and error-code names must be entered into OpenAPI only after review. No current OpenAPI/API-contract edits were made in P0.

## Current P1 coordination status

The user confirmed contributor agreement and authorized P1 only. See the [recorded P1 compatibility contract](authorization-responsibilities-and-gates.md#p0-closure-and-p1-coordination-record--16-december-2026). It supersedes the earlier P0-only gate wording for migration-free P1 work. Migration reservations remain unconfirmed; future schema changes and later API/lifecycle cutovers remain gated. No future operation is enabled by this record.

## P2 coordination — 16 December 2026

User confirmation: Phoebe agreed to reserve **V16 for Kelvin P2 authorization**. V16 is RESERVED exclusively for this phase. V17 and V18 remain UNRESERVED. P1 acceptance is approved. P2 is authorized; P3–P7, lifecycle/ownership cutover and wizard changes remain prohibited. Existing lifecycle-to-Project lock ordering applies.

## P3 coordination — current

User-provided confirmation: Phoebe explicitly confirmed Flyway **V17 is available and reserved for Kelvin's P3 lifecycle migration**. V17 is reserved exclusively for approved project lifecycle and ownership changes; V18 remains UNRESERVED. P3 is authorized within its approved scope. No setup wizard, creation authorization flow or Setup Operator delegation is included.

## P4 coordination — 16 December 2026

User-provided confirmation: Phoebe confirmed Flyway **V18 is reserved for Kelvin's P4 project creation authorization and server-owned setup work**. V18 is RESERVED exclusively for P4. P4 is authorized by the user within the stated scope; P5–P7, frontend wizard redesign, commit, push and deployment remain unauthorized. D01–D19 remain authoritative. The API routes, DTO names, revision-token mechanics and compatibility details in this document remain PROPOSED and require shared review; the migration reservation does not approve them.

### P4 technical contract review — current

The detailed route, DTO, error, revision, idempotency, transaction, and frontend integration contract is recorded in [P4 creation and setup API contract](p4-creation-setup-api-contract.md). Kelvin authorized that exact baseline for implementation. Phoebe and the frontend developer have not personally approved it; provide them a complete change report and handoff without attributing approval. The P4 scope and D01–D19 remain authoritative. Do not begin the wizard redesign or unrelated P5–P7 functionality.
