# P4 creation and setup API contract

**Status: APPROVED TECHNICAL BASELINE FOR P4 IMPLEMENTATION.** Kelvin authorized this contract revision for implementation on 2026-12-16. The three scoped interpretations below are included. This authorization does not claim that Phoebe or the frontend developer personally approved the contract. D01–D19, the P4 scope, and V18 reservation remain authoritative and are not reopened.

### Kelvin's scoped interpretations (not full-contract approval)

1. No fixed numeric Manager appointment cap applies by default. An operator may appoint eligible Managers within Admin-configured restrictions; self-promotion and indirect privilege escalation remain prohibited.
2. Step 1 creates a `PENDING_SETUP` project without completing methodology setup. Step 2 requires explicit operator confirmation of the supported methodology.
3. The current authorized Setup Operator may activate after successful backend validation; no additional Owner approval is required. Setup authority expires atomically.

All routes use `/api/v1`. Actor identity comes from the authenticated WorkSync principal, never from a request-body actor ID. Require strict JSON types, reject unknown fields, and use the existing `ProjectErrorResponse` shape:

```json
{
  "code": "SETUP_REVISION_CONFLICT",
  "message": "The project setup has changed; reload it and retry.",
  "timestamp": "2026-01-01T12:00:00Z"
}
```

Error messages must not disclose hidden project, account, grant, or work data.

## Routes and access

| Method and route | Access and result |
|---|---|
| `GET /projects/creation-authorizations/me` | Active user; only their unexpired, unrevoked, unconsumed authorizations and safe fields |
| `GET /admin/users/{userId}/project-creation-authorizations` | Admin; authorization history for the selected user |
| `POST /admin/users/{userId}/project-creation-authorizations` | Admin; issue a structured authorization and append governance audit |
| `PATCH /admin/project-creation-authorizations/{authorizationId}` | Admin; revise expiry or revoke, with revision and reason |
| `POST /projects` | Active user with a matching structured authorization; persist Step 1 as `PENDING_SETUP` |
| `GET /projects/{projectId}/creation-receipt` | Creator or Admin; limited receipt/status projection only |
| `GET /projects/setup-assignments` | Current operator; safe summaries of their pending assignments, including Full Setup recovery |
| `GET /projects/{projectId}/setup` | Current operator; Owner/Admin receive only the governance projection required for their setup actions |
| `PATCH /projects/{projectId}/setup/basics` | Current operator; update the original basics fields |
| `PUT /projects/{projectId}/setup/methodology` | Current operator; confirm the supported methodology |
| `PUT /projects/{projectId}/setup/configuration` | Current operator; replace supported setup work-type/view configuration |
| `GET /projects/{projectId}/setup/eligible-users` | Current operator; restricted active-user selection |
| `POST /projects/{projectId}/setup/members` | Current operator; explicitly assign one permanent non-Owner membership |
| `PUT /projects/{projectId}/setup/operator` | Admin for initial assignment; designated Owner or Admin for reassignment under policy |
| `PATCH /admin/projects/{projectId}/setup-policy` | Admin; set restrictions on Owner reassignment and operator Manager appointments |
| `POST /projects/{projectId}/setup/activation` | Current operator; validate and activate atomically |
| `POST /projects/{projectId}/setup/cancellation` | Owner or Admin; cancel a pending project with an audit reason |
| `GET /admin/projects?status=PENDING_SETUP` | Existing Admin directory; discover pending projects, including those awaiting initial operator assignment |
| `PUT /admin/projects/{projectId}/owner` | Existing P3 Admin-only appointment route; designate the protected Owner |
| `POST /admin/projects/{projectId}/ownership-transfer` | Existing P3 Admin-only transfer route; preserve its current eligibility and lifecycle rules |
| `GET /projects/{projectId}/governance-audit` | Owner or otherwise explicitly permitted governance actor; project-filtered records |
| `GET /admin/governance-audit` | Current Admin governance audit access; includes user-level creation authorization events |

`POST /projects` does not fall back to legacy direct `PROJECT_CREATE` grants. Existing grant records remain preserved but do not authorize the redesigned creation flow unless represented by a valid structured authorization. The existing Admin project directory and ownership routes are reused rather than duplicated.

## DTOs

### Creation authorizations

`POST /admin/users/{userId}/project-creation-authorizations` requires an RFC 4122 UUID `Idempotency-Key` header and this body:

```json
{
  "mode": "ONE_TIME",
  "extent": "FULL_SETUP",
  "expiresAt": "2026-12-31T23:59:59Z",
  "reason": "Approved project creation access"
}
```

`mode` is `ONE_TIME` or `ONGOING`; `extent` is `FULL_SETUP` or `LIMITED_CREATION`. Expiry is mandatory and must be in the future. Issuing an authorization requires an active target account. The response includes only `id`, `mode`, `extent`, `status`, `expiresAt`, and `revision`. A matching idempotency replay returns the original authorization; reusing the key with a different normalized payload conflicts.

The Admin GET response includes the current `revision` for each authorization. PATCH requires that authorization's ETag in `If-Match` and accepts at least one of `expiresAt` or `revoked: true`, plus a nonblank `reason`. Revocation is terminal. A consumed one-time authorization cannot be reused or extended. Changing/revoking an authorization affects future creations only; it does not revoke a setup assignment already committed to a project.

The user-facing list omits issuer notes, audit details, and other users' data. A consumed one-time authorization is not offered for selection.

### Step 1 creation

`POST /projects` requires an RFC 4122 UUID `Idempotency-Key` header and this body:

```json
{
  "creationAuthorizationId": "uuid",
  "name": "Project name",
  "description": "Optional description",
  "requirements": "Optional requirements",
  "scope": "Optional scope",
  "deliverables": "Optional deliverables",
  "successCriteria": "Optional success criteria",
  "startDate": "2026-01-01",
  "dueDate": "2026-06-30"
}
```

The eight basics fields retain the current `CreateProjectRequest` validation and names; `methodology` is deliberately absent from Step 1. The client cannot provide creator, Owner, operator, status, or membership identities. The server records the authenticated creator immutably and creates a pending project and server setup state with `methodologyConfirmed: false`. The existing `projects.methodology` column remains `SIMPLE_TASKING` as its required, unconfirmed value; this does not mark the Step 2 decision complete.

For `FULL_SETUP`, the creator is recorded as the initial temporary operator. For `LIMITED_CREATION`, no operator or permanent membership is created. Neither extent assigns ownership or membership automatically.

The receipt response is limited to:

```json
{
  "receiptId": "uuid",
  "projectId": "uuid",
  "status": "PENDING_SETUP",
  "mode": "FULL_SETUP",
  "ownerAssignment": "AWAITING_ADMIN",
  "operatorAssignment": "ASSIGNED_TO_CREATOR",
  "setupRevision": 1,
  "permittedNextAction": "CONTINUE_SETUP"
}
```

For Limited Creation, `operatorAssignment` is `AWAITING_ADMIN` and `permittedNextAction` is `WAIT_FOR_OPERATOR`. The receipt contains no private workspace, membership, or Work Items/Bugs data. New requests return `201`; a matching replay returns the original receipt with `200` and `Idempotency-Replayed: true`.

`GET /projects/{id}/creation-receipt` returns this same safe receipt to its creator or an Admin. It is not a substitute for operator authorization on setup endpoints.

### Setup state and changes

`GET /projects/{id}/setup` returns an authoritative setup projection with `projectId`, `status`, `setupRevision`, `creationMode`, ownership/operator assignment states, persisted basics, `methodology`, `methodologyConfirmed`, configured work types/views, safe membership summaries, validated completion steps, and `allowedActions`. It returns an `ETag` representing the same `setupRevision`. Owner/Admin projections omit operator-only configuration and any private work data they do not otherwise have permission to access.

`GET /projects/setup-assignments` returns paged, safe pending-project summaries for the current operator only. It is not a substitute for the existing membership-based project listing.

Every setup mutation requires `If-Match` with the exact ETag from the latest setup projection:

* Basics PATCH accepts only the existing basics fields.
* Methodology PUT accepts `{"methodology":"SIMPLE_TASKING"}`. It marks server-side setup progress confirmed only after validating the submitted value. The existing `projects.methodology` value remains unchanged; `AGILE_PLANNING` is rejected and no unsupported methodology is enabled.
* Configuration PUT accepts `workTypes` and optional supported `views`; `TASK` and `BUG` are mandatory, `EPIC` and `STORY` remain optional. It cannot grant supplemental permission bundles.
* Membership POST accepts one target `userId`, a current project role (`MANAGER`, `MEMBER`, or `VIEWER`), and a valid responsibility only where the existing membership model requires it. It cannot assign Owner or mutate P2 profiles/bundles. Target users must be active and eligible under existing membership rules.

The operator may not use this endpoint to appoint themselves as a permanent Manager, appoint/transfer an Owner, change the operator assignment, rewrite permission profiles, grant nondelegable powers, or cause an indirect expansion of their own authority. An explicit self-assignment to an ordinary `MEMBER` or `VIEWER` membership may be made only if existing membership eligibility permits; no permanent membership is created automatically. Only the current operator may invoke setup membership assignment; a Manager membership does not itself delegate Setup Operator authority or grant access to setup-policy, Owner, profile, or bundle administration. Manager appointments are allowed by default, subject only to Admin-configured restrictions and active-user eligibility.

The setup policy request is:

```json
{
  "ownerMayReassignOperator": true,
  "managerAppointmentLimit": 2,
  "reason": "Restrict temporary setup delegation"
}
```

This request requires the current setup ETag in `If-Match`. `managerAppointmentLimit` is an optional non-negative integer restriction; `null` means no fixed numeric cap. The default is `null`, so the operator may appoint any number of eligible Managers unless the Admin configures a restriction. A configured limit counts successful operator-appointed Managers during this setup, monotonically, and cannot be bypassed by removing/demoting a Manager. It does not constrain Admin governance operations or the protected Owner appointment. The policy defaults to Owner reassignment enabled. Admin may always assign/reassign an operator and may disable Owner reassignment.

The operator request is:

```json
{
  "userId": "uuid",
  "reason": "Assigning a replacement setup operator"
}
```

An Admin may make the initial assignment to an unassigned Limited project. Reassignment is allowed to the designated Owner only when `ownerMayReassignOperator` is true; Admin may override. The target must be an active account. Reassignment preserves setup progress, increments the assignment generation, revokes the prior operator's temporary setup authority, and does not change permanent membership. Reassigning the already-current operator is a no-op.

The existing Admin-only Owner appointment endpoint remains the sole Owner designation path. The Owner must satisfy the P3 eligible active MANAGER membership invariant. An operator cannot appoint or transfer the Owner.

Activation is an empty-body POST with `If-Match`. The currently authorized Setup Operator may activate directly after all required setup validations, including supported methodology/configuration and the eligible Admin-designated Owner, succeed. No additional Owner approval is required. Success atomically changes the project to `ACTIVE` and expires setup authority. Cancellation accepts `{"reason":"..."}` and `If-Match`; it is allowed only to the Owner or Admin for a pending project, is terminal, and atomically expires setup authority. Both operations append governance audit events in the same transaction. Activation's audit reason is server-generated as `Validated setup activated`; cancellation uses the supplied reason.

The setup ETag revision starts at 1 and increments exactly once for each successful state-changing setup operation, including policy or operator changes and activation/cancellation. A no-op does not increment it. No client-supplied step number or completion flag is authoritative.

## Errors and status codes

All structured project/setup errors use `ProjectErrorResponse` (`code`, `message`, `timestamp`). The exact proposed codes are:

| Status | Error codes |
|---|---|
| 400 | `INVALID_PROJECT_REQUEST`, `INVALID_CREATION_AUTHORIZATION_REQUEST`, `INVALID_SETUP_REQUEST`, `IDEMPOTENCY_KEY_REQUIRED`, `INVALID_IDEMPOTENCY_KEY` |
| 401 | Existing unauthenticated response |
| 403 | `PROJECT_SETUP_ACCESS_DENIED`, `CREATION_AUTHORIZATION_REQUIRED` |
| 404 | `PROJECT_NOT_FOUND`, `CREATION_AUTHORIZATION_NOT_FOUND` |
| 409 | `CREATION_AUTHORIZATION_UNAVAILABLE`, `IDEMPOTENCY_KEY_REUSED_WITH_DIFFERENT_REQUEST`, `PROJECT_NOT_PENDING_SETUP`, `SETUP_OPERATOR_INELIGIBLE`, `SETUP_MANAGER_APPOINTMENT_LIMIT_REACHED`, `SETUP_SELF_PROMOTION_FORBIDDEN`, `SETUP_VALIDATION_FAILED`, `PROJECT_OWNER_REQUIRED_FOR_ACTIVATION`, `SETUP_CANCELLATION_CONFLICT` |
| 412 | `SETUP_REVISION_CONFLICT` |
| 428 | `SETUP_PRECONDITION_REQUIRED` when `If-Match` is absent |

An authorization ID that does not belong to the authenticated user is reported as `CREATION_AUTHORIZATION_NOT_FOUND`. A known own authorization that is expired, revoked, or consumed reports `CREATION_AUTHORIZATION_UNAVAILABLE`. A reused idempotency key with a different normalized payload is a conflict. For a resource that must remain undisclosed, return the existing safe 404 behavior rather than 403.

Field-level validation must not echo secret-bearing values. OpenAPI must define each new operation and error before implementation; global exception handlers must not turn stale revisions, setup conflicts, or hidden-resource denials into success-shaped responses.

## Idempotency, transactions, and locking

The project-creation idempotency scope is `(authenticated creator, POST /projects, Idempotency-Key)`. The Admin issuance scope is `(authenticated Admin, target user, POST authorization, Idempotency-Key)`. Persist a canonical normalized-payload fingerprint and the original safe result for each. Same key and same payload returns that result; same key with a different payload conflicts. A project-creation replay is checked after revalidating the creator's current active account but before requiring a still-available grant, since it creates no new project and returns only the original safe receipt.

Creation, one-time grant consumption, project row, setup state, receipt, and creation audit commit or roll back together. The key reservation is transactional: concurrent identical requests serialize on its unique key, and a failed first transaction leaves no consumed grant or durable receipt. Distinct keys racing for one one-time authorization serialize on its row; at most one succeeds. Ongoing authorizations serialize per grant but remain usable until expiry/revocation. Cancellation does not refund a consumed authorization. A retry after an unknown network outcome must reuse the same key and exact payload; changed intent uses a new key only after the client has established that no creation was committed.

Preserve the established writable `READ_COMMITTED` ordering:

1. Lock and refresh all affected Users lifecycle rows in deterministic UUID order.
2. For creation, reserve/check the idempotency key, then lock and validate the structured authorization.
3. For an existing project, lock the Project, then setup, membership, and other dependent rows.
4. Write the audit record in the same transaction.

Admin issue/revoke operations lock the target user's lifecycle row before the authorization row. Candidate active-state checks for operator and membership assignment hold the target user's lifecycle lock through commit. Assignment/reassignment, activation, cancellation, membership, and setup policy changes validate the current project/setup revision and current authorization under these locks. This retains the Users → Project → setup/membership/work-record direction; no JWT claim, cached capability, or browser state authorizes a write.

## Frontend and module compatibility

The existing wizard visual flow is unchanged in P4. Step 1 posts immediately and stores the server project ID, exact idempotency key, and last ETag locally only as recovery hints. Server receipt/setup responses are authoritative. On timeout, retry with the same key and exact payload; on a mismatched-key conflict, do not silently create another project.

Full Setup continues the current wizard using setup GET/PATCH/PUT and rehydrates from server state after refresh or another device. Limited Creation stops after the receipt and can only view that receipt/status; it is not shown an Owner workspace or setup controls. Operators recover through `/projects/setup-assignments`, even if they have no permanent membership. On activation, the frontend reloads authorization and navigates to whatever access the user independently holds; it must not assume Owner or permanent membership.

Temporary setup authority is separate from P2 profiles, supplemental bundles, role membership, and ordinary project authorization. It is valid only for the current assigned operator while status is `PENDING_SETUP`; reassignment, activation, and cancellation invalidate it in the same transaction. Setup endpoints cannot alter P2 profiles/bundles or access private work records. Pending/cancelled projects remain unavailable to ordinary project and Work Items/Bugs mutations; their existing lifecycle checks remain authoritative after activation. Existing Owner archive, membership categories/responsibilities, Viewer privacy, and project/work data are unchanged.

P4 reuses V16 append-only governance audit storage for creation authorization, project creation, operator assignment/reassignment, activation, and cancellation. User-level authorization events use `project_id = null`; project setup events use the project ID. The audit API exposes governance records only and does not imply access to private work. No applied migration is changed; V18 must be additive.

## D01–D19 alignment and explicit review points

No intentional product-policy deviation from the approved D01–D19 rules is proposed. The contract maps the recorded rules as follows:

| Approved rule | Contract mapping | Status |
|---|---|---|
| Creator attribution, Owner designation, operator assignment, and permanent membership are separate | Persist creator identity; Full Setup creator is only the initial temporary operator; no automatic Owner or membership | Aligned |
| Full Setup and Limited Creation remain distinct | Full Setup receives temporary setup authority; Limited Creation receives a safe receipt and awaits Admin operator assignment | Aligned |
| Owner appointment/transfer is protected Admin governance | Reuse the P3 Admin-only ownership routes; operator cannot appoint or transfer Owner | Aligned |
| Setup authority is temporary and bounded | Derive it from current operator assignment plus `PENDING_SETUP`; expire it atomically on reassignment, activation, or cancellation; do not extend it to P2 bundles/profiles or work records | Aligned |
| Default setup authority permits eligible Manager appointment without self-promotion; Admin may restrict it | No numeric limit by default; Admin may configure a per-setup Manager appointment restriction; block self-promotion and indirect authority expansion | Consistent with D13; exact restriction DTO/storage remains for technical review |
| Step 1 persists pending state before methodology confirmation | Create pending with `methodologyConfirmed=false`; keep the existing required `SIMPLE_TASKING` value unconfirmed; Step 2 explicitly confirms it | Consistent with Kelvin's clarification and existing schema; V13 is not changed |
| Operator activates directly after validation, without Owner approval | Current assigned Setup Operator invokes activation after backend validation, including the Admin-designated Owner/MANAGER invariant | Directly aligned with D07; route/revision/transaction details remain for technical review |
| Existing membership categories, Viewer privacy, P2 authorization, and Work Items/Bugs constraints remain | Keep setup membership separate from bundles/profiles; retain active-project and module-owned contextual checks | Aligned |

The existing schema supports this methodology flow without setting the column to `NULL` or changing V13: `projects.methodology` is `NOT NULL DEFAULT 'SIMPLE_TASKING'` with a constraint that only permits `SIMPLE_TASKING`; the JPA field is also non-null and `updatable=false`. Therefore, Step 1 stores that required value but separately records `methodology_confirmed=false` in a new server-owned setup-state record (not present in the current schema), exposed as `methodologyConfirmed` in the API. Step 2 validates the explicit `SIMPLE_TASKING` choice and changes the confirmation state, not the immutable project methodology. The current `Project.pendingSetup` factory accepts a supported methodology and initializes the normal core work types; the setup flow must not infer methodology completion from those defaults. V18 remains additive under Kelvin's implementation authorization.

The three recommendations are incorporated as proposed contract clarifications, not as approval of routes, DTOs, error handling, revision semantics, locking, or frontend behavior. No intentional deviation from D01–D19 is identified in these clarifications. Other technical details remain subject to Phoebe's and the frontend developer's review.

## P4 coordination and review status

| Reviewer | Agreement |
|---|---|
| Kelvin | Authorized this exact technical baseline for P4 implementation |
| Phoebe (Auth / Work Items / Bugs) | No personal approval claimed; provide a complete report of changes affecting their modules |
| Frontend developer | No personal approval claimed; provide a complete API/setup contract and integration handoff |

P4 backend implementation and V18 schema work are authorized on this baseline. Keep the six-step frontend wizard redesign and permission-management UI within P5/P6; do not begin unrelated P5–P7 work. Record every Auth/Work Items/Bugs integration change in the final report and handoff. No personal approval by Phoebe or the frontend developer is implied by this authorization.

## P4 implementation, verification, and handoff

P4 backend implementation is complete. The code adds the V18 authorization/setup persistence, `ProjectCreationSetupService`, the structured creation and setup endpoints, request/response DTOs, and transactional stores. Existing Admin Owner appointment now advances the pending setup revision. Users integration uses the existing lifecycle lock and adds the narrow active/non-member lookup required by setup. Auth integration is limited to CORS support for `If-Match` and `Idempotency-Key`, exposing `ETag` and `Idempotency-Replayed`. No P4-specific Work Items/Bugs production code or frontend wizard/UI was added; the existing lifecycle and work-operation guards remain in force.

The final source review also corrected authorization-issuance idempotency ordering: a matching key now replays its original safe result before checking whether the grant has expired or its recipient is still active. New requests still require a future expiry and an active recipient. Integration coverage verifies both behaviors.

Final verification used the isolated PostgreSQL instance and `./mvnw -q verify`:

| Verification | Result |
|---|---|
| Complete Maven test suite | 1,354 tests; 0 failures, 0 errors, 0 skipped across 75 suites |
| P4 creation/setup integration tests | 16 passed |
| V18 migration integration tests | 2 passed |
| Fresh schema through V18 | 17 migrations applied successfully; Flyway validation passed |
| Populated V17 → V18 | Exactly one migration applied; prior table-row fingerprints and prior Flyway history were preserved; validation passed; a repeat migration applied zero migrations |
| Final security review | No unresolved security findings |

### Phoebe / backend integration handoff

* **Projects:** `ProjectController`, `AdminProjectCreationAuthorizationController`, `ProjectCreationSetupService`, and the P4 authorization/setup stores and DTOs implement structured grants, idempotent creation, setup/operator operations, activation, and cancellation. The existing Admin Owner appointment path updates the pending setup revision.
* **Users:** `UserRepository` and `UserDirectoryService` provide the restricted active/non-member selection used by setup. Existing Users lifecycle locking serializes actor and target eligibility checks with account lifecycle changes.
* **Auth:** `SecurityConfig` allows the setup concurrency/idempotency headers and exposes the response headers. No authentication or token semantics were changed.
* **Work Items/Bugs:** no P4-specific production changes; pending/cancelled project guards and existing Viewer/privacy constraints remain unchanged and are covered by the regression suite.
* **Governance:** V16 append-only audit storage is reused for authorization issue/update/revoke, creation, operator assignment/reassignment, methodology/configuration confirmation, activation, and cancellation.

Phoebe's personal approval is not claimed. No frontend code was changed. Frontend integration should adapt the existing wizard to submit Step 1 with `Idempotency-Key`, retain the returned project ID and ETag as recovery hints, use server setup state as authoritative, and recover operators through `/projects/setup-assignments`. On retries, send the same key and payload; on activation, reload the user's independently held access. The six-step wizard redesign and permission UI remain out of P4. Frontend developer approval is not claimed.

**P4 verdict: PASS.** This closes P4 only; it does not authorize or begin P5–P7.
