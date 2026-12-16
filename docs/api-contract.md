# Module 1 API contract

**Status: Auth and Users Step 5B Parts 1 and 2 are implemented in main.** Part 1 provides profile and
administrator reads; Part 2 adds approval, rejection and block/unblock endpoints.
Auth registration, login and password-reset behavior is reused unchanged.
Users V7 implements direct PROJECT_CREATE permission replacement. Future role management and in-app Notifications endpoints remain planned.

[openapi.yaml](openapi.yaml) records the supplied OpenAPI 3.0.3 contract, version 0.3.0. It is the detailed schema reference for review. [Contract review notes](module1-contract-review-notes.md) record the supplied scope and security considerations. Agree changes in a pull request before implementing controllers or frontend clients.

## Endpoint scope

Base URL: `http://localhost:8080/api/v1`. JSON requests/responses. The implemented Users operations use `Authorization: Bearer <JWT>`; public Auth registration/login opt out. All administrator operations require `ROLE_ADMIN` and `STATUS_ACTIVE`.

| Status | Method and path | Behavior / draft contract |
| --- | --- | --- |
| IMPLEMENTED — MAIN (AUTH) | POST /auth/register | Auth-owned; public; 201 safe user, PENDING_APPROVAL/USER, no token |
| IMPLEMENTED — MAIN (AUTH) | POST /auth/login | Auth-owned; public; 200 accessToken, tokenType, expiresIn and safe user |
| IMPLEMENTED — MAIN (AUTH) | POST /auth/forgot-password | Auth-owned reset-code request; draft path mismatch below |
| IMPLEMENTED — MAIN (AUTH) | POST /auth/reset-password | Auth-owned reset confirmation; draft path mismatch below |
| IMPLEMENTED — MAIN (USERS STEP 5B) | GET /users/me | Own profile; ACTIVE or PENDING_APPROVAL |
| IMPLEMENTED — MAIN (USERS STEP 5B) | PUT /users/me | Update own names and phone number only; ACTIVE or PENDING_APPROVAL |
| IMPLEMENTED — MAIN (USERS STEP 5B) | GET /admin/users | ACTIVE ADMIN; optional status filter and pagination |
| IMPLEMENTED — MAIN (USERS STEP 5B) | GET /admin/users/{userId} | ACTIVE ADMIN; retrieve one account; 404 if absent |
| IMPLEMENTED — MAIN (USERS STEP 5B) | PATCH /admin/users/{userId}/approve | ACTIVE ADMIN; PENDING_APPROVAL → ACTIVE |
| IMPLEMENTED — MAIN (USERS STEP 5B) | PATCH /admin/users/{userId}/reject | ACTIVE ADMIN; PENDING_APPROVAL → REJECTED; optional reason |
| IMPLEMENTED — MAIN (USERS STEP 5B) | PATCH /admin/users/{userId}/status | ACTIVE ADMIN; ACTIVE ↔ BLOCKED; never a substitute for approval |
| PLANNED | GET /notifications | ACTIVE only; own notifications; PENDING_APPROVAL denied |
| PLANNED | PATCH /notifications/{notificationId}/read | ACTIVE only; own notification only; 200 updated NotificationRecord |
| PLANNED — LATER | POST /auth/logout | Actually revoke presented JWT; 204 only after revocation |
| IMPLEMENTED — MAIN (USERS V7) | PATCH /admin/users/{userId}/permissions | ACTIVE ADMIN replaces direct grants; stored/effective permissions returned |
| PLANNED — LATER | PATCH /admin/users/{userId}/role | Change system role under high-trust administrator policy |

In-app notification endpoints remain planned. The YAML explicitly marks the remaining logout and system-role operations with `x-implementation-phase: later`.

## Implemented Users behavior

See [Users REST endpoints](users-rest-endpoints.md) for the exact security and response contract.
The implemented single-user operations return UserResponse: UUID id, firstName, lastName, email,
phoneNumber, role, status, createdAt, updatedAt, stored permissions and derived effectivePermissions. No credentials.
The administrator list wraps these in content/page/size/totalElements (`UserPageResponse`
in Java, `PagedUsers` in OpenAPI). Its optional `status` filter uses AccountStatus;
`page` defaults to 0 (minimum 0), and `size` defaults to 20 (range 1–100).
Ordering is fixed at `createdAt DESC, id DESC`.

Profile PUT requires nonblank firstName and lastName (at most 80 characters each),
plus an E.164 phoneNumber. Every other JSON field is rejected with 400.
The current user's UUID comes only from WorkSyncPrincipal.

Missing, invalid or expired authentication returns 401. Auth's existing filter
also declines authentication for BLOCKED/REJECTED accounts, resulting in 401.
Authenticated ordinary USER accounts and pending ADMIN accounts receive 403 on
administrator operations. Users validation/missing-user errors use safe
code/message/timestamp JSON with 400/404; Auth's 401/403 responses retain their
existing format.

## Main-branch security and automated test setup

The updated main-branch SecurityConfig allows PENDING_APPROVAL accounts to GET and
PUT /api/v1/users/me. Notification access under /api/v1/notifications/** requires
STATUS_ACTIVE; pending accounts cannot access it, including account-related
notifications. Administrator routes require both ROLE_ADMIN and STATUS_ACTIVE.
In-app notification endpoints remain planned despite their security rule.

Auth now requires EmailNotificationService, and the shared application
configuration includes the email profile. Automated tests must replace email
delivery with a mock; they must never use live SMTP. See the
[Users test setup](users-rest-endpoints.md#automated-test-setup) for details.

## Administrator account lifecycle — Part 2

- PATCH /admin/users/{userId}/approve: PENDING_APPROVAL → ACTIVE.
- PATCH /admin/users/{userId}/reject: PENDING_APPROVAL → REJECTED; optional JSON
  `{"reason":"..."}`, at most 500 characters. An omitted body or empty object is valid.
- PATCH /admin/users/{userId}/status: required JSON `{"status":"BLOCKED"}` or
  `{"status":"ACTIVE"}`; optional reason of at most 500 characters. Only ACTIVE →
  BLOCKED and BLOCKED → ACTIVE are supported; this cannot approve or restore rejected users.

Unknown JSON properties on reason/status requests are rejected with 400. Reasons are
validated but not stored, logged or sent in notifications; no reason persistence,
audit trail or notification delivery is implemented. Responses contain only UserResponse.

The acting UUID comes from WorkSyncPrincipal. Auth's route chain requires ROLE_ADMIN
and STATUS_ACTIVE; the service rechecks these from current database state under a
transaction lock. Self-blocking and blocking the last ACTIVE ADMIN return safe 409
errors. Invalid transitions return 409; missing targets return 404; invalid requests
return 400. Auth retains its existing 401/403 handling.

PostgreSQL transaction advisory lock (1465075027, 1) serializes Users updates across
instances until commit/rollback. The active-admin count and block occur under that
lock, including the trusted one-argument service method. Profile/password writes use
the same lock and refresh managed entities so stale full-row updates cannot restore
an earlier account status. These operations require READ_COMMITTED and fail closed
when joined to a higher-isolation outer transaction. No schema migration is needed.

Future Users write paths, role changes or administrator maintenance tools must follow
this locking protocol. Direct SQL bypasses application safeguards. Serializing Users
updates trades write throughput for a simple consistent invariant; reads remain unlocked.
The guard preserves an existing active administrator; it does not provision the first one.

## Auth-owned password-reset path mismatch

The current AuthController and draft OpenAPI use different paths:

| Operation | AuthController (current code) | Draft OpenAPI |
| --- | --- | --- |
| Request reset code | POST /api/v1/auth/forgot-password | POST /api/v1/auth/password-reset/request |
| Confirm reset | POST /api/v1/auth/reset-password | POST /api/v1/auth/password-reset/confirm |

The Auth owner must reconcile these before client integration. This documentation
review does not rename either route or change Auth-owned endpoint contracts.

## Draft request and response expectations

- Registration requires **all five** fields: firstName, lastName, email, phoneNumber and password. Names: 1–80 characters; email: valid format, at most 254 characters; phoneNumber: E.164 (for example `+254712345678`); password: 12–128 characters. Do not silently trim/truncate passwords. Public registration cannot set role, status or permissions.
- Login accepts email/password. AuthResponse contains accessToken, tokenType `Bearer`, expiresIn in seconds and a safe user. The example 900-second lifetime is illustrative. Pending users can obtain tokens but remain restricted by the backend. BLOCKED/REJECTED accounts cannot obtain tokens.
- The draft UserRecord (used by other planned contracts) contains opaque string id, firstName, lastName, email, phoneNumber, **role** (singular), status, permissions and createdAt; updatedAt is optional. IDs are strings, not a UUID contract. Passwords and hashes never appear in responses.
- Profile PUT requires firstName, lastName and phoneNumber. It cannot change email, role, status or permission grants. Email changes require a later verification flow.
- Account statuses: PENDING_APPROVAL, ACTIVE, REJECTED, BLOCKED. System roles: USER, ADMIN. Users V7 implements named organization grants, initially PROJECT_CREATE, with no automatic grant on approval; Step 5B did not implement these grants. Project roles are separate future memberships.
- List responses contain **content**, page, size and totalElements. Pages are zero-based; size defaults to 20 and is bounded to 1–100. User lists support an account status filter; notifications support READ/UNREAD status.
- NotificationRecord contains id, type, title, message, status and createdAt, with optional nullable readAt. Types: ACCOUNT_REGISTERED, ACCOUNT_APPROVED, ACCOUNT_REJECTED, ACCOUNT_BLOCKED and GENERAL. Another user's notification cannot be read or modified through these endpoints; a read-update attempt returns 404 when missing/not owned.
- The draft proposes errors using **application/json** with code, message and timestamp, plus optional fieldErrors containing field/message pairs. This replaces the earlier Problem Details proposal. Never include passwords, hashes, SQL or stack traces.

Expected error statuses: 400 invalid input, 401 invalid/missing/expired authentication, 403 forbidden access or blocked/rejected login, 404 missing resource, 409 duplicate email or invalid account transition, and 429 rate limiting. See the YAML for each operation's declared responses. These are draft expectations for other operations; the implemented Users behavior and inherited Auth security responses are described above.

## Team decisions still needed before implementation

Finalize JWT signing/key rotation, token lifetime, browser storage, CORS/CSRF behavior, prompt status/role/permission changes on existing tokens, and the later revocation/refresh strategy. Browser token disposal must not be presented as server-side revocation. Define secure one-time first-admin provisioning, audit logging and email normalization/uniqueness. For future endpoints, agree pagination sorting and detailed validation behavior. The implemented Users reads already use fixed ordering, and profile updates reject whitespace-only names. The supplied YAML is a draft and some operations do not yet enumerate malformed-input or blocked-token error cases; review those before implementation.

Email verification, rate limiting/abuse protection, administrator MFA as appropriate, and a complete token lifecycle policy remain production-readiness work outside Users Step 5B. Password-reset code is implemented in main, with the path mismatch noted above; this step does not assess its production readiness. Email delivery failure must not roll back an otherwise successful registration or approval.

## Modules 2 and 3 — V13 contract extension (operation-level implementation status)

Source: `WorkSync_M2_M3_Implementation_Agreement_V13_Kelvin_Phoebe.docx`,
23 November 2026, read in full. This agreement supplies contract requirements;
its sample Git commands, Java file lists and deployment procedures are context,
not instructions to implement modules or release them in this change.

OpenAPI version **0.3.0**, specification **3.0.3**, adds Projects (M2, Kelvin) and
Work Items/Bugs (M3, Phoebe). Project creation, eligible-user lookup and membership GET/POST
are merged into main. Project GET list/details and PATCH details are merged through PR #19. Effective permissions
is merged through PR #20; ownership transfer is merged through PR #21. Configuration GET/PATCH is merged through PR #22; milestones are merged through PR #23; archive PATCH is merged through PR #25; preference GET/PATCH and V11 persistence are merged into main; other Projects operations remain planned. Work Items core mutations, assignments, subtasks and relationship operations are merged through PR #13 and PR #24; this integration adds their shared archive/configuration write-lock boundary. Bugs lifecycle and work summaries are merged through PR #26. Existing Module 1 paths, operations, schemas,
error definitions and public Auth security overrides are preserved. The earlier
Module 1 sections above describe that baseline. This creation slice does not implement
other M2/M3 endpoints, feature activation, frontend screens or deployment changes.

### Shared authorization and architecture

All new operations require a verified Bearer JWT and a currently ACTIVE account.
Obtain actor UUID only from WorkSyncPrincipal. Recheck current project membership,
responsibility and per-record authority server-side; browser role labels and
stale JWT claims are not authority. System ADMIN is not private-project access.
A blocked/rejected token may produce 401 under existing Auth filtering; an
otherwise authenticated actor without project capability receives 403. Unknown,
cross-project or deliberately non-disclosable resource IDs produce 404.

Projects owns project authorization, memberships and writable/archive checks.
Work Items owns scoped work records, assignment state, bug transitions,
independent verification and history. Cross-module calls use public Java service
contracts/immutable DTOs within the monolith, never repositories or JPA entities.
M2 overview calls M3 summaries. These are not inter-service HTTP calls.

| Actor | Authority and limits |
| --- | --- |
| ACTIVE + PROJECT_CREATE | Create a private project; atomically become its Owner and initial MANAGER. Account approval/ADMIN does not grant PROJECT_CREATE. |
| Owner | Protected designation plus MANAGER membership; exclusively appoint/remove/demote Managers and archive. Cannot remove/demote self while Owner. Owner appointment and transfer are Administrator-only. |
| Additional MANAGER | Edit project/settings/milestones; manage Members/Viewers; create enabled Epic/Story/Task, assign and triage. Cannot administer other Managers or Owner. |
| MEMBER + TECHNICAL_LEAD | Create enabled Epic/Story/Task, assign work, triage; designate QA verifier only. No project administration. |
| MEMBER + DEVELOPER | No official Task/subtask creation or assignment. Execute assigned Tasks, report Bugs and submit assigned fixes. No Epic/Story creation. |
| MEMBER + QA_TESTER | Report bugs, read permitted internal/testing work; verify only if designated for that bug. No ordinary development-task creation or generic progress mutation. |
| VIEWER | Safe selector/project summary, own effective permissions, sanitized milestones, delivery summary/progress only. No raw work, bugs, internal summary, team directory, project configuration or preferences. |

Only MEMBER has exactly one responsibility. MANAGER and VIEWER have none; OpenAPI
`oneOf` enforces this conditional membership request shape. Targets must be ACTIVE.
Administrator ownership transfer requires an existing ACTIVE Manager, is atomic, and
leaves the old Owner a Manager. Owner appointment is Administrator-only for an
ownerless PENDING_SETUP/CANCELLED project and requires an existing ACTIVE Manager.
Competing mutations must preserve a valid Owner/Manager. Removal/reassignment of
members with existing work requires final policy.

All M2/M3 writes reject ARCHIVED projects with 409. Historical authorized reads
remain available. Views never grant work rights: disabling LIST/BOARD removes
availability without deleting records. Overview and Planning remain core. Six-step
setup does not require completing brief/hierarchy at creation. Preferences apply
to MEMBER only, one per project/current user; disabled/disallowed choices fall back
to Planning or another authorized enabled page. Managers' separate preference
screens and Viewer preferences are deferred.

### Bug lifecycle and independent verification

Bugs are Work Items with type BUG and the same UUID; subtasks are TASK records
with a parent. Generic create/update/assignment routes cannot bypass specialized
bug operations. Reproduction steps, expected/actual result and description are
required plain text; reporter comes from principal. Severity is impact, priority
is urgency. No upload/attachment-URL contract is introduced.

| From | Operation / actor | To |
| --- | --- | --- |
| New | Report by Manager or Member | REPORTED |
| REPORTED | BEGIN_TRIAGE by Manager/Lead | TRIAGE |
| TRIAGE | ACCEPT with eligible fixer by Manager/Lead | ASSIGNED |
| ASSIGNED | Start work by assigned fixer | IN_PROGRESS |
| IN_PROGRESS | Submit fix by assigned fixer, independent verifier designated | READY_FOR_VERIFICATION |
| READY_FOR_VERIFICATION | Designated verifier PASS | CLOSED; VERIFIED history event |
| READY_FOR_VERIFICATION | Designated verifier FAIL | REOPENED |
| REOPENED | Authorized triage/reassignment | ASSIGNED, then fixer starts IN_PROGRESS |
| REPORTED or TRIAGE | Reasoned INVALID/DUPLICATE outcome by Manager/Lead | CLOSED, triage outcome recorded; no verification PASS |
| IN_PROGRESS | Manager/Lead changes fixer | ASSIGNED; new fixer must start work |

The fixed bug status set is REPORTED, TRIAGE, ASSIGNED, IN_PROGRESS,
READY_FOR_VERIFICATION, REOPENED and CLOSED. PASS/FAIL are verification results;
INVALID/DUPLICATE are recorded triage outcomes, not statuses. Successful fix
verification closes with PASS; triage disposal closes with a reason and
INVALID/DUPLICATE outcome, without fabricating PASS or VERIFIED history.
BEGIN_TRIAGE is a request action; ACCEPT records ACCEPTED disposition.
Duplicate targets must be another BUG in the same project, with no self/cycles.
There is no VERIFIED or AWAITING_VERIFICATION status or generic bug-status PATCH.
Failed verification is the reopen operation; no separate unrestricted reopen route.
All unlisted transitions return 409. All actors must be ACTIVE and retain eligible
membership; no mutation is allowed on an archived project.

POST `/projects/{projectId}/bugs/{bugId}/start-work` is retained as an agreed
explicit route: assigned fixer only, ASSIGNED -> IN_PROGRESS, with atomic
START_WORK actor/time/state history. Being Manager/Lead is not a start-work override.

Fixer assignment/reassignment is limited to ASSIGNED/IN_PROGRESS/REOPENED.
A changed fixer in IN_PROGRESS resets to ASSIGNED; REOPENED also returns to
ASSIGNED. Conflicting verifier assignment is invalidated; historical attempt
submitter remains immutable. Verifier designation is allowed in ASSIGNED,
IN_PROGRESS or REOPENED only. READY_FOR_VERIFICATION assignment changes return
409 rather than changing the pending attempt's identity. These rules, state
changes and history must be atomic under concurrent requests.

Only the assigned fixer submits a fix. Only the designated ACTIVE eligible
verifier records PASS/FAIL, and **a fixer may never verify their own fix**, even
if Manager. Preserve the submitter of the specific fix attempt so reassignment
cannot evade this rule. Manager may designate another eligible independent
Member/Manager for one bug; Lead may select QA only. This does not promote roles
or create a project-wide VERIFY_BUG grant. Recheck eligibility and status at
verification, serialize competing verification/assignment changes, and retain
append-only actor/time/state and attempt history. No eligible independent person
means fix submission returns 409 and the bug remains IN_PROGRESS. No waiting
status is introduced. Phoebe's Work Items module owns these records, fixer/verifier
assignments, transitions and history; Kelvin's Projects module owns membership,
ACTIVE participant eligibility and project authorization.

### Persisted triage details and history

BugResponse always includes nullable `triageOutcome`, `triageReason` and
`duplicateOfBugId`. Before a disposition they are null; BEGIN_TRIAGE alone does
not set one. ACCEPT records ACCEPTED; its explanation may be null. INVALID and
DUPLICATE require a nonblank explanation. Only DUPLICATE populates duplicateOfBugId;
it must identify a different BUG Work Item in the same project, with no duplicate
cycle. References never grant access and require scoped type/project validation.

Phoebe's Work Items domain persists the current decision and lifecycle change
atomically, together with actor/time/state and the three decision fields in
append-only bug history. BugHistoryResponse includes these nullable fields;
non-triage events use null for decision fields, and historical triage events retain
their original values. Later changes cannot rewrite earlier decision history.
Exact persistence mapping/Flyway allocation remains a foundation decision; this
PR adds no migration or working persistence implementation.

### Role-specific effective permission responses

GET `/projects/{projectId}/permissions/me` retains EffectiveProjectPermissionsResponse
as its role-discriminated union. MANAGER/MEMBER receive
InternalProjectPermissionsResponse: role, responsibility, isOwner, effective
actions and authorized project configuration. Internal ProjectResponse also uses
that internal permissions variant.

VIEWER receives ViewerProjectPermissionsResponse only: role VIEWER, null
responsibility, isOwner false, actions containing only VIEW_PROJECT, and
availableDeliveryFeatures currently empty. DELIVERY_SUMMARY, MILESTONES and
DELIVERY_PROGRESS remain future values until those delivery APIs are implemented. Availability is computed server-side for existing delivery
surfaces; it never means data is approved for publication. Unpublished content
remains omitted/null. No configuration, enabled work types, LIST/BOARD options,
internal reports or administrative capabilities appear in the Viewer shape;
unknown/extra fields are rejected by the schema. Publication mechanics remain
planned and unchanged.

### Request, response and validation conventions

UUID project/user/work/bug/milestone references are scoped and validated. Return
safe DTOs, never entities, password hashes or private directory data. Requests
reject unknown fields; patch objects require at least one supported property.
Dates use ISO date, timestamps date-time; startDate cannot exceed dueDate after
patch application. Server services must enforce cross-field, role, hierarchy,
state and concurrent integrity rules that OpenAPI cannot encode.

Membership changes use complete role/responsibility replacement. Ordinary work
updates exclude project/type/creator/assignee/parent mass assignment; dedicated
assignment routes enforce eligible ACTIVE Member/Manager targets. Manager/Lead
planning rights never permit fabricating another person's completion history.
Bug reporter/status/fixer/verifier cannot be supplied in a report request.

Lists reuse content/page/size/totalElements; page >= 0, size 1–100, default 20.
Default ordering is createdAt DESC, id DESC; members tie-break on userId,
milestones use dueDate ASC/id ASC, bug history createdAt ASC/id ASC. Work-list
sort/filter/group vocabularies are controlled whitelists, not arbitrary query or
property expressions. Role-specific queues use the principal for my fixes,
reported-by-me and my verifications; filters never enlarge visibility.

M2/M3 errors reuse application/json ApiError (code/message/timestamp, optional
fieldErrors): 400 malformed/invalid fields, 401 missing/invalid authentication,
403 insufficient capability, 404 unknown/cross-project/non-disclosable resource,
409 archived/duplicate/ownership/lifecycle/assignment conflicts. Provider errors,
SQL, stack traces and secrets must not be returned. A new M2M3Conflict reusable
response preserves the existing Module 1 account-transition response unchanged.

### Controlled personal preferences

MEMBER only; Manager/Viewer editing remains deferred. Values are fixed below:

| Field | Controlled values / checks |
| --- | --- |
| preferredView | PLANNING, LIST, BOARD; LIST/BOARD require project enablement |
| landingPage | TECHNICAL_OVERVIEW (Lead), DEVELOPMENT_OVERVIEW (Developer), TESTING_OVERVIEW (QA), PLANNING, LIST, BOARD; role/view checks apply |
| filters | type, ordinary status, bugStatus, priority, assignedToMe only; status/bugStatus mutually exclusive and compatible with type |
| sort | CREATED_AT_DESC, DUE_DATE_ASC, PRIORITY_DESC; id DESC tie-breaker, null due dates last |
| groupBy | NONE, STATUS, ASSIGNEE, TYPE |

Unknown fields or enum values return 400. A recognized selection that is no longer
available resolves to PLANNING for both effective view and landing page, including
after role or feature changes. Supplied filters replace the filter object; `{}`
clears filters. Preferences cannot enable features, override record/action
permissions or reveal inaccessible work. MEMBER-only personal presentation is
separate from Manager-controlled project configuration.

### Viewer publication: deny publication by default

Viewer responses contain only client-safe high-level delivery progress/status and
approved milestone information; never internal tasks, bugs, team, assignments,
technical notes, private activity or sensitive project brief. Selector/project
summary and own permissions remain limited metadata routes, not internal browsing.

A Manager must explicitly determine that the exact milestone title/date/status or
aggregate snapshot is publishable. Internal existence, completion or membership
never counts as publication approval. Projects owns publication authorization and
the Viewer projection; Work Items supplies only sanitized approved aggregate
inputs. Approval persistence, approval/revocation endpoints, snapshot freshness
and the percentage formula remain **planned contract decisions**. No working
publication feature or endpoint is invented here.

Until that mechanism is reviewed and available, return an empty approved milestone
list, null completionPercent and null deliveryStatus; do not fall back to internal
records. Zero means an explicitly approved actual zero, not missing publication.
Internal milestone endpoints remain authorized for Manager/Member; Viewer receives
only approved ClientMilestoneResponse fields. This policy covers delivery-summary,
delivery-progress and the Viewer branch of milestone reads equally.

### Proposals and unresolved decisions (pending final review)

`x-contract-decision: proposed-pending-review` marks schema/operation proposals.
Agreed security invariants above apply regardless of eventual vocabulary.

- Ordinary statuses TODO/IN_PROGRESS/IN_REVIEW/DONE; final transitions and
  role/field-by-type edit/assignment matrix still require review.
- Optional EPIC -> STORY -> TASK -> TASK subtask, at most one subtask level;
  standalone tasks require neither Story nor Epic. Same-project, acyclic
  hierarchy/link validation mandatory. Confirm optional milestone association.
- Member internal directory scope is proposed from the agreement's "as agreed"
  wording. Viewer never has directory access.
- Ordinary creation starts TODO; omitted ordinary priority and initial bug priority
  default to MEDIUM as a pending-review proposal. Initial priority LOW/MEDIUM/HIGH
  (URGENT deferred), severity
  LOW/MEDIUM/HIGH/CRITICAL, links RELATES_TO/BLOCKS and delivery NOT_STARTED/IN_PROGRESS/DELIVERED need final approval. Milestone PLANNED/ACHIEVED lifecycle and 200-character title limit are now approved as specified below.
- Remaining Work Items name/title/affected-area limits of 200 and fix-reference limit 500 remain
  proposals, not claimed V13 decisions; the milestone title limit is approved. Preference whitelists above
  are now defined. Completion calculation, approval persistence/revocation and
  client-safe milestone publication mechanics remain planned decisions.
- V5/V6/V7 are merged. POST `/projects` now uses the transactional Users PROJECT_CREATE guard;
  creation atomically inserts the Project and creator Owner/MANAGER membership.
- Inactive-owner recovery, member removal with assignments, exact cross-module
  Java signatures/packages, and shared Flyway version allocation remain open.
  Main contains V1/V3/V4/V5/V6/V7; no migration is changed by this creation slice.
- Home-wide invitations/assignments, calendar/Gantt, advanced Scrum, custom roles,
  workflow customization, automation, files and integrations remain deferred.

### M2/M3 operation inventory (see operation-level implementation markers)

All paths below are relative to `/api/v1`; `{projectId}` consistently names the
agreement's project `{id}`. The YAML contains each request, response, error and
operation-specific authorization rule.

| Module | Method and path | Operation |
| --- | --- | --- |
| M2 | POST `/projects` | Create private project |
| M2 | GET `/projects` | List accessible projects |
| M2 | GET `/projects/{projectId}` | Read project |
| M2 | PATCH `/projects/{projectId}` | Update project details |
| M2 | GET `/projects/{projectId}/members` | List internal team |
| M2 | POST `/projects/{projectId}/members` | Add ACTIVE project participant |
| M2 | PATCH `/projects/{projectId}/members/{userId}` | Change role or responsibility |
| M2 | DELETE `/projects/{projectId}/members/{userId}` | Remove project participant |
| M2 | POST `/projects/{projectId}/ownership-transfer` | Transfer project ownership |
| M2 | GET `/projects/{projectId}/permissions/me` | Read effective project permissions |
| M2 | GET `/projects/{projectId}/configuration` | Read internal feature configuration |
| M2 | PATCH `/projects/{projectId}/configuration` | Update project-wide configuration |
| M2 | GET `/projects/{projectId}/preferences/me` | Read own workspace preferences |
| M2 | PATCH `/projects/{projectId}/preferences/me` | Update own workspace preferences |
| M2 | GET `/projects/{projectId}/milestones` | Read project milestones |
| M2 | POST `/projects/{projectId}/milestones` | Create milestone |
| M2 | PATCH `/projects/{projectId}/milestones/{milestoneId}` | Update milestone |
| M2 | GET `/projects/{projectId}/overview` | Read role-aware internal overview |
| M2 | GET `/projects/{projectId}/delivery-summary` | Read client-safe delivery summary |
| M2 | PATCH `/projects/{projectId}/archive` | Archive project |
| M3 | POST `/projects/{projectId}/work-items` | Create epic, story or task |
| M3 | GET `/projects/{projectId}/work-items` | Query internal work for List/Board/backlog |
| M3 | GET `/projects/{projectId}/work-items/{workItemId}` | Read internal work item |
| M3 | PATCH `/projects/{projectId}/work-items/{workItemId}` | Update ordinary work planning/progress |
| M3 | PATCH `/projects/{projectId}/work-items/{workItemId}/assignee` | Assign ordinary work |
| M3 | POST `/projects/{projectId}/work-items/{workItemId}/subtasks` | Create child TASK |
| M3 | POST `/projects/{projectId}/work-items/{workItemId}/links` | Link same-project work items |
| M3 | POST `/projects/{projectId}/bugs` | Report BUG Work Item |
| M3 | GET `/projects/{projectId}/bugs` | Query internal bug queues |
| M3 | GET `/projects/{projectId}/bugs/{bugId}` | Read specialized BUG details |
| M3 | POST `/projects/{projectId}/bugs/{bugId}/triage` | Triage or reassign reopened BUG |
| M3 | PATCH `/projects/{projectId}/bugs/{bugId}/assignee` | Assign/reassign BUG fixer |
| M3 | PATCH `/projects/{projectId}/bugs/{bugId}/verifier` | Designate independent BUG verifier |
| M3 | POST `/projects/{projectId}/bugs/{bugId}/start-work` | Start assigned BUG fix |
| M3 | POST `/projects/{projectId}/bugs/{bugId}/submit-fix` | Submit assigned fix for verification |
| M3 | POST `/projects/{projectId}/bugs/{bugId}/verification` | Verify or reopen a BUG fix |
| M3 | GET `/projects/{projectId}/bugs/{bugId}/history` | Read append-only BUG history |
| M3 | GET `/projects/{projectId}/work-summary` | Read internal work aggregates |
| M3 | GET `/projects/{projectId}/delivery-progress` | Read client-safe progress aggregate |

### Added M2/M3 schemas

`AddProjectMemberRequest`, `AssignBugVerifierRequest`, `AssignWorkItemRequest`, `BugHistoryPageResponse`, `BugHistoryResponse`, `BugPageResponse`, `BugResponse`, `BugSeverity`, `BugStatus`, `BugTriageOutcome`, `ClientDeliveryStatus`, `ClientDeliverySummaryResponse`, `ClientMilestonePageResponse`, `ClientMilestoneResponse`, `ClientWorkProgressSummary`, `CreateMilestoneRequest`, `CreateProjectRequest`, `CreateSubtaskRequest`, `CreateWorkItemLinkRequest`, `CreateWorkItemRequest`, `EffectiveProjectPermissionsResponse`, `InternalProjectPermissionsResponse`, `ViewerProjectPermissionsResponse`, `MilestonePageResponse`, `MilestoneResponse`, `MilestoneStatus`, `OrdinaryWorkItemResponse`, `ProjectAction`, `ProjectConfigurationResponse`, `ProjectLandingPage`, `ProjectMemberPageResponse`, `ProjectMemberResponse`, `ProjectOverviewResponse`, `ProjectPageResponse`, `ProjectPreferenceFields`, `ProjectPreferenceResponse`, `ProjectResponse`, `ProjectResponsibility`, `ProjectRole`, `ProjectStatus`, `ProjectSummaryResponse`, `ProjectView`, `ReportBugRequest`, `SubmitBugFixRequest`, `TransferOwnershipRequest`, `TriageBugRequest`, `UpdateMilestoneRequest`, `UpdateProjectConfigurationRequest`, `UpdateProjectMemberRequest`, `UpdateProjectPreferenceRequest`, `UpdateProjectRequest`, `UpdateWorkItemRequest`, `VerificationResult`, `VerifyBugRequest`, `WorkItemLinkResponse`, `WorkItemLinkType`, `WorkItemPageResponse`, `WorkItemPriority`, `WorkItemResponse`, `WorkItemStatus`, `WorkItemSummaryResponse`, `WorkItemType`.


## Users V7 organization permissions

See [Users permissions](users-permissions.md) for persistence, the Admin replacement
API and Projects transaction contract. V5 Projects foundation, V6 Work Items foundation
and V7 organization permissions (including PROJECT_CREATE) are merged into main.
POST `/api/v1/projects` is merged into main through PR #17. It creates the creator's designated Owner/MANAGER membership
automatically. Eligible-user selection and membership GET/POST are merged through PR #18; membership updates/removal are implemented locally in the membership lifecycle slice below.
Existing migrations are preserved; the verified sequence is V1/V3/V4/V5/V6/V7.

Compatibility clarification: the legacy draft permission route used an opaque
UserId example and omitted 409. The implemented route uses actual Users UUIDs and
returns 409 INVALID_PERMISSION_TARGET when an inactive target would receive a NEW
grant. All existing response fields remain; permissions and effectivePermissions
are additive. Revoke inactive targets with an empty array; unchanged stored grants
may remain, but never confer effective access while inactive.

### Project creation implementation

POST `/api/v1/projects` returns 201 and the agreed ProjectResponse. Actor identity comes
only from WorkSyncPrincipal. ACTIVE status and a current direct PROJECT_CREATE grant
are checked by Users.requirePermissionForWrite inside an outer writable READ_COMMITTED
transaction, before Projects writes. ADMIN alone grants no creation authority. Revocation
is serialized by the existing Users lifecycle lock, held through Project/membership commit.
Validation rejects unknown properties, non-string JSON values for all text fields,
blank/overlong names and reversed date ranges. Optional text fields may be omitted;
explicit null text values are rejected, matching their non-nullable OpenAPI definitions.
Dates may be omitted or null and retain the existing date parsing rules.
Safe responses use 400 for invalid bodies, 401 for unauthenticated callers, 403 for
missing effective permission (pending accounts receive 403; Auth rejects blocked/rejected tokens with 401), and 409 for persistence conflicts after rollback.

Project creation returns `permissions.role=MANAGER`, `responsibility=null`,
`isOwner=true` and current implemented Owner capabilities.
V8 persists project configuration. V12 enables all four work types for existing projects; new projects default to TASK/BUG. Optional views start empty.
GET/PATCH configuration is merged through PR #22. Overview and Planning remain mandatory. Supported feature activation is enforced by the coordinated Work Items boundary. Only implemented backend capabilities are advertised. Creation-only Owner
metadata is not reused for other actors; internal responses derive their role,
Owner designation and actions from current membership.

Project creation tests include a real deferred Owner/MANAGER foreign-key failure at
outer commit, not only a simulated repository exception. The complete populated
response shape and nested creation defaults are asserted. Automated evaluation of
responses against the entire OpenAPI schema remains a follow-up; no new generic
schema-validation infrastructure is introduced in this slice.

## Project team management — merged through PR #18

POST `/projects` is merged through PR #17. The following additions are implemented
in main through PR #18; membership PATCH/DELETE,
frontend work remains planned; archiving is implemented on feature/projects-archiving, ownership transfer is merged through PR #21, and project details updates are merged through PR #19:

| Endpoint | Authorization and behavior |
| --- | --- |
| GET `/projects/{projectId}/eligible-users` | Current ACTIVE Owner/MANAGER; archived project 409; excludes all existing members in PostgreSQL |
| POST `/projects/{projectId}/members` | Owner adds MANAGER/MEMBER/VIEWER; additional MANAGER adds MEMBER/VIEWER only; 201 safe member response |
| GET `/projects/{projectId}/members` | ACTIVE Owner/MANAGER and MEMBER; VIEWER denied; archived team remains readable |

All actor identities come from WorkSyncPrincipal. ADMIN and PROJECT_CREATE grants
alone never provide project access. Unknown/non-disclosable projects return 404;
known participants lacking capability return 403. Bad request/UUID/pagination data
returns 400. Archived writes, duplicate memberships and missing/inactive targets
return safe 409 without disclosing target account details. MEMBER requires one
TECHNICAL_LEAD/DEVELOPER/QA_TESTER responsibility; MANAGER/VIEWER require none.
Unknown body properties, including ownership fields, are rejected. Owner designation
is never changed. Member responses follow the agreed fields plus additive `isOwner`;
no email, phone, account status or credentials appear in internal team responses.

### Deliberate lookup dependency

Users owns UserSelection (id, firstName, lastName, email), bounded ACTIVE search,
and user repository access. No general public or authenticated directory endpoint
is exposed. Projects authorizes Owner/MANAGER access before calling Users. The
explicitly approved read-only Users query references the existing V5 table
`project_members(project_id,user_id)` using NOT EXISTS. This deliberate SQL schema
coupling avoids loading all users/members and permits identical ACTIVE/search/
exclusion predicates for page content and totalElements. Renaming that Projects
schema requires coordination with Users. There is no cross-domain repository access,
JPA relationship or new migration. Search is optional, trimmed/case-insensitive literal
full-name/email substring matching (max 100); % and _ are literal. Ordering is fixed
lower(last_name), lower(first_name), id ASC. Pages are zero-based, size 1–100, default 20.

Team pages use createdAt DESC,userId DESC and batch-load safe display names only for
that page's users, including inactive existing members. Membership is not silently
removed when an account is blocked. The agreed policy permits current ACTIVE
Project Owners, MANAGERs and MEMBERs to view the internal team directory. VIEWERs
must not access it. Eligible-user search remains restricted to Owner/MANAGER.

### Account lifecycle concurrency

Additions run in one writable READ_COMMITTED transaction. A trusted Users lookup
write guard joins it with MANDATORY propagation, reuses the exact V7 lifecycle
advisory lock, and checks current ACTIVE actor state using a scalar query. Projects
then locks/refetches the Project row and rechecks membership/Owner rules. A fresh
ACTIVE target query occurs under the same Users lock before insertion. All locks
remain until outer commit/rollback. Blocking winning the lock prevents an addition;
a successful insertion winning the lock commits before blocking can finish. Existing
V7 permission checks and lock semantics remain unchanged. The existing unique
project/user constraint remains authoritative for concurrent duplicates. No existing
migration, Auth, Notifications, Work Items or frontend behavior is modified.

Team endpoint pagination is validated before repository access. The supported offset
is `(long) page * size <= 2147483647`, with page >= 0 and size 1–100. Unsupported
offsets return safe 400 INVALID_PROJECT_REQUEST; the exact maximum offset is accepted
(e.g. page=2147483647,size=1) and returns an empty page with the matching total when
beyond the available rows. These bounds apply only to the team endpoints and the
Users directory helper; no unrelated pagination behavior is changed.

## Projects list, details and updates — merged through PR #19

Project Creation (PR #17), Team Management (PR #18), and these list/details/update
endpoints (PR #19) are merged; other planned routes retain their existing status:

| Endpoint | Behavior |
| --- | --- |
| GET `/projects` | ACTIVE actor's own memberships only; optional status filter; safe ProjectSummaryResponse pages |
| GET `/projects/{projectId}` | Current ACTIVE participant; internal ProjectResponse for Owner/MANAGER/MEMBER, safe summary for VIEWER |
| PATCH `/projects/{projectId}` | Current ACTIVE Owner/MANAGER only; partial brief/date update; archived projects reject writes |

No ADMIN or PROJECT_CREATE bypass exists. The list query joins current project
memberships in PostgreSQL, filters status before pagination/counting, and fixes
createdAt DESC,id DESC ordering. Only status/page/size are accepted. Offset validation
uses long arithmetic and the existing 2147483647 maximum. Empty memberships return
empty content; hidden/missing project IDs return safe 404. Viewers never receive
creator/Owner identifiers, briefs, team data, internal configuration or permissions.
The summary contains only id/name/status plus the actor's role/responsibility/isOwner.
Internal responses compute those permissions from the actor's actual membership;
optional-feature configuration is persisted by V8, with V12 compatibility backfill and new-project TASK/BUG defaults; actions reflect implemented capabilities.

PATCH tracks field presence: omitted values retain their current stored values;
explicit null clears startDate/dueDate only. All six text fields require JSON strings;
name must remain nonblank and <=200 characters. Unknown/protected properties,
empty patches, malformed dates and invalid merged date ranges return safe 400.
Validation applies after merging the patch with the locked current Project, so
concurrent partial updates preserve each other's omitted fields. The outer writable
READ_COMMITTED transaction reuses Users' existing ACTIVE-actor lifecycle guard
before the Project row lock, then refreshes and rechecks authority/status. No new
Users interface, permission grant, migration or ownership/membership change is needed.
The complete transaction rolls back on failure; updatedAt changes on persisted edits.
Ownership transfer is implemented in the separate slice below. Archive, member
PATCH/DELETE, feature settings and frontend work remain outside this slice. No new unresolved contract decisions are introduced;
previous configurable-feature policy and generic response-schema validation remain
follow-ups.

## Effective project permissions — merged through PR #20

GET `/api/v1/projects/{projectId}/permissions/me` is merged through PR #20. Identity comes only from WorkSyncPrincipal. The read-only service
reuses ProjectAccessService.getMemberAccess, which checks current ACTIVE account,
current membership/responsibility, Owner designation and project lifecycle from the
database. Missing or non-disclosable projects return safe 404; neither ADMIN nor a
PROJECT_CREATE organization grant bypasses membership.

The approved action-vocabulary update describes implemented Projects APIs only:

| Participant | ACTIVE project actions |
| --- | --- |
| Owner | VIEW_PROJECT, VIEW_PROJECT_TEAM, VIEW_PROJECT_CONFIGURATION, UPDATE_PROJECT_DETAILS, UPDATE_PROJECT_CONFIGURATION, SELECT_ELIGIBLE_USERS, ADD_PROJECT_MEMBER, ADD_PROJECT_MANAGER, TRANSFER_PROJECT_OWNERSHIP, VIEW_PROJECT_MILESTONES, CREATE_PROJECT_MILESTONE, UPDATE_PROJECT_MILESTONE, ARCHIVE_PROJECT |
| Additional MANAGER | VIEW_PROJECT, VIEW_PROJECT_TEAM, VIEW_PROJECT_CONFIGURATION, UPDATE_PROJECT_DETAILS, UPDATE_PROJECT_CONFIGURATION, SELECT_ELIGIBLE_USERS, ADD_PROJECT_MEMBER, VIEW_PROJECT_MILESTONES, CREATE_PROJECT_MILESTONE, UPDATE_PROJECT_MILESTONE |
| MEMBER / TECHNICAL_LEAD | VIEW_PROJECT, VIEW_PROJECT_TEAM, VIEW_PROJECT_CONFIGURATION, VIEW_PROJECT_MILESTONES, VIEW_PROJECT_PREFERENCES, UPDATE_PROJECT_PREFERENCES |
| MEMBER / DEVELOPER | VIEW_PROJECT, VIEW_PROJECT_TEAM, VIEW_PROJECT_CONFIGURATION, VIEW_PROJECT_MILESTONES, VIEW_PROJECT_PREFERENCES, UPDATE_PROJECT_PREFERENCES |
| MEMBER / QA_TESTER | VIEW_PROJECT, VIEW_PROJECT_TEAM, VIEW_PROJECT_CONFIGURATION, VIEW_PROJECT_MILESTONES, VIEW_PROJECT_PREFERENCES, UPDATE_PROJECT_PREFERENCES |
| VIEWER | VIEW_PROJECT |

Archived projects retain only viewing actions: VIEW_PROJECT for everyone and
VIEW_PROJECT_TEAM, VIEW_PROJECT_CONFIGURATION and VIEW_PROJECT_MILESTONES for Owner/MANAGER/MEMBER, plus VIEW_PROJECT_PREFERENCES for MEMBER only. ADD_PROJECT_MEMBER means adding MEMBER
or VIEWER, with existing responsibility rules; only Owner may ADD_PROJECT_MANAGER.
Ownership transfer is now advertised only to the ACTIVE Owner of a non-archived project.
Demotion and member removal remain unadvertised; ARCHIVE_PROJECT is advertised only to the current Owner on ACTIVE projects. Configuration read/update actions are merged through PR #22; milestone actions are merged through PR #23. Implemented Work Items actions are included with role/responsibility and enabled-type checks; delivery publication remains unadvertised. Record-specific authorization remains mandatory.

Internal ProjectPermissionsResponse includes role, primary responsibility,
isOwner, current actions and the persisted enabledViews/enabledWorkTypes. Existing creation
and internal details/update responses use the same shared calculation. Overview
and Planning remain mandatory; V8 persists feature settings without enabling work functionality. VIEWER uses a separate closed DTO with role VIEWER, null
responsibility, isOwner false, actions [VIEW_PROJECT], availableDeliveryFeatures [].
It contains no configuration, account/participant identifiers or internal controls.
Future delivery availability never implies publication approval.

Action responses are descriptive navigation/presentation snapshots, not write
authorization. Each server operation continues to enforce current authority, and
writes retain the existing V7 lifecycle-lock and Projects transaction boundaries.
The effective-permissions slice introduced no migration or cross-module implementation. The configuration slice below adds V8 persistence; feature activation, Work Items/delivery APIs and other planned Projects mutations remain separate work.

## Ownership transfer — P3 lifecycle cutover

POST `/api/v1/projects/{projectId}/ownership-transfer` remains a compatibility route,
but current ACTIVE Administrator authority is required. The canonical Admin route
is POST `/api/v1/admin/projects/{projectId}/ownership-transfer`; PUT
`/api/v1/admin/projects/{projectId}/owner` appoints an Owner to an ownerless
PENDING_SETUP/CANCELLED project. Each body contains one required UUID
`newOwnerUserId` and a required 20–1000 character governance `reason`;
unknown/malformed/null values return safe 400. Targets must be
currently ACTIVE MANAGER members of that same project. Invalid targets return safe
409 PROJECT_OWNERSHIP_CONFLICT; archived transfer returns 409 PROJECT_ARCHIVED;
non-Administrators receive 403.

Writable READ_COMMITTED transactions acquire the existing Users lifecycle lock
before the Project row lock, refresh project state, then lock and refresh the target
membership and recheck current ACTIVE account state. Transfer preserves both
MANAGER memberships and changes only owner_user_id. Appointment is limited to
ownerless PENDING_SETUP/CANCELLED projects. V17 retains the deferred composite
Owner/MANAGER FK and requires an Owner for ACTIVE/ARCHIVED projects; failure rolls
back atomically. Both operations return only ProjectOwnershipResponse (projectId,
status and ownerUserId), never the project brief or participant data.

An active Administrator may perform a separate exception-only archive operation at
POST `/api/v1/admin/projects/{projectId}/archive-override`. The request requires
`reasonCode` (`LEGAL_REGULATORY`, `SECURITY_ABUSE`, or `OWNER_UNAVAILABLE`),
a 20–1000 character `justification`, and a 3–100 character conservative
`reference` for the first two codes. A reference is optional for
`OWNER_UNAVAILABLE`. The operation requires ACTIVE project status and archives
only lifecycle status; it does not add membership or workspace authority. The audit
write is in the same transaction and rollback occurs if audit persistence fails.

Project Owner archive authority is unchanged. Ownership transfer is not advertised
as a member action; current Administrator identity is checked from Users state, not
JWT role claims. Project listing and details return safe summaries for
PENDING_SETUP/CANCELLED projects; these states expose only VIEW_PROJECT and reject
normal project and Work Items/Bugs operations. ARCHIVED projects retain existing
authorized historical reads. No setup wizard, creation authorization flow or Setup
Operator delegation is part of P3.

Membership PATCH/DELETE are now implemented locally on the current integration branch under the
approved M2/M3 impact-check contract below; they are not yet merged. Ownership transfer
remains separate and is required before changing the designated Owner.


## Project configuration — merged through PR #22

GET and PATCH `/api/v1/projects/{projectId}/configuration` are merged through PR #22. Ownership transfer is merged through PR #21.
V8 adds `project_enabled_views(project_id, view)` and
`project_enabled_work_types(project_id, work_type)`, with composite primary keys,
Projects foreign keys and allowed-value checks. V13 on feature/v2-projects-core-policy makes TASK/BUG mandatory and persists SIMPLE_TASKING.
Optional views remain empty by default; Overview and Planning are always available.
This supersedes the earlier response-only temporary configuration defaults.

GET requires a current ACTIVE Owner/MANAGER/MEMBER. VIEWER receives 403 for an
accessible project; missing/non-disclosable projects return 404. ADMIN and
PROJECT_CREATE provide no membership bypass. Authorized internal archived reads
remain available. PATCH requires Owner/MANAGER and rejects archived projects with
409. A writable READ_COMMITTED transaction holds the existing Users lifecycle lock
before the Project row lock, refreshes current state and rechecks membership.
Concurrent patches serialize; omitted collections are preserved, supplied arrays
replace only that collection. Empty enabledViews clears optional views; explicitly supplied
enabledWorkTypes must include TASK and BUG, otherwise safe 400; EPIC/STORY remain optional.

Supported configuration includes LIST/BOARD and mandatory TASK/BUG with optional EPIC/STORY. V13 preserves existing views and optional type selections; it only adds missing core pairs.
Unknown fields/values, duplicates, null collections/elements, scalar coercion and
empty PATCH objects are also rejected.
Feature activation is enforced on creation under the shared lifecycle/Project transaction boundary. Optional hierarchy remains optional. Disabling settings never deletes or changes Work
Items, assignments, relationships or history. Work Items integration changes are isolated on its module branch.

Internal ProjectResponse and permissions/me return actual persisted settings;
Viewer projections never contain configuration. VIEW_PROJECT_CONFIGURATION is
advertised to internal participants, including on archived projects.
UPDATE_PROJECT_CONFIGURATION is advertised to Owner/MANAGER only on ACTIVE
projects. Implemented Work Items actions are advertised; delivery publication remains unadvertised. These hints
never replace endpoint authorization. Personal preferences and V11 persistence are merged into main.

Configuration authorization refreshes the actor's managed membership before checking
its role/responsibility, including when called from a writable outer transaction.
PATCH performs that refresh only after acquiring Users lifecycle and Project row
locks. Future membership writers must acquire the same lifecycle -> Project lock
order before changing membership and recheck current authority; this slice does
not implement membership role changes/removal. No caller may enter the write
service while holding conflicting Project/membership locks ahead of lifecycle locks.


## Project milestones — merged through PR #23

GET/POST `/api/v1/projects/{projectId}/milestones` and PATCH
`/api/v1/projects/{projectId}/milestones/{milestoneId}` are merged through PR #23. V9 adds project_milestones with required UUID id,
project_id, title, due_date, status and creation/update timestamps. Project FK uses
ON DELETE RESTRICT; index (project_id, due_date, id) supports fixed stable ordering.
No automatic milestones or publication records are created; V1–V8 remain unchanged.

Creation requires a nonblank string title of at most 200 characters and a required
strict YYYY-MM-DD calendar date (years 0001–9999). There is no future-date or
project-date-range restriction. New status is always PLANNED; clients cannot set
projectId, id or status at creation. PATCH supports only title, dueDate and status;
omitted fields remain unchanged, while nulls, unknown fields, invalid JSON types
and empty objects return sanitized 400.

Approved lifecycle: PLANNED may change title/date and transition to ACHIEVED in
one atomic update. ACHIEVED is terminal: actual title/date changes or reverting
to PLANNED return 409 MILESTONE_CONFLICT. Repeating current status without actual
changes is a no-op, preserving timestamps. Missing or cross-project milestones
return safe 404 MILESTONE_NOT_FOUND after project authorization.

Current ACTIVE Owner/MANAGER/MEMBER can read internal paginated milestones.
VIEWER receives a separately constructed empty ClientMilestonePageResponse with
content=[] and totalElements=0, without querying internal milestone records/counts.
No publication approval, delivery capability or internal fallback is introduced.
Only Owner/MANAGER can create (201) or update (200). ADMIN and PROJECT_CREATE alone
never confer project access. Archived projects allow authorized reads but reject
all mutations with 409. Pagination uses page >= 0, size 1–100/default 20, bounded
integer offsets calculated with long arithmetic, dueDate ASC then id ASC.

Mutations use writable READ_COMMITTED transactions and Users lifecycle -> Project
row -> milestone row lock order. Project, membership and milestone state are
refreshed before decisions to prevent stale managed-entity authorization or lost
updates. Failure rolls back the entire operation. Future membership/archiving
writers must use the same lifecycle -> Project ordering and recheck authority.

VIEW_PROJECT_MILESTONES is advertised to internal participants, including archived
projects. CREATE_PROJECT_MILESTONE/UPDATE_PROJECT_MILESTONE are advertised only to
Owner/MANAGER on ACTIVE projects. VIEWER gets no publication/milestone action;
its listing endpoint remains an empty privacy-preserving response. Other Work
Items capabilities and supported feature activation are included in the coordinated local integration; delivery publication remains unavailable.


## Project archiving

PATCH `/api/v1/projects/{projectId}/archive` is merged into main through PR #25. Only the current ACTIVE designated Owner may archive. Additional
Managers, Members, Viewers, ADMIN and PROJECT_CREATE alone cannot bypass ownership.
Known non-Owner participants receive safe 403; unknown/nondisclosable projects 404.
Project ID requires canonical 8-4-4-4-12 hexadecimal UUID text (either case). The
endpoint is bodyless; nonempty bodies, shortened/nonstandard UUIDs return safe 400.

Only ACTIVE -> ARCHIVED is allowed. Repeated Owner archive returns 409
PROJECT_ARCHIVED. The response is 200 ProjectResponse with ARCHIVED status and
permissions recalculated after the change, preserving Owner/MANAGER metadata and
read actions only. ARCHIVE_PROJECT appears solely for the current Owner of an
ACTIVE project. No migration, restore, delete or general status setter is added.
Only status and updatedAt change; ownership, team, configuration, milestones, Work
Items and historical records remain intact. Archiving neither publishes data nor
changes feature enablement or milestone completion.

The writable READ_COMMITTED transaction acquires the existing V7 Users lifecycle
lock before the Project pessimistic row lock. Project and membership are refreshed
before current Owner authorization. The complete operation rolls back on failure.
All implemented Projects mutation services share compatible lock ordering and
refresh/recheck archived state: details, membership addition, ownership transfer,
configuration, milestones and competing archive. If another mutation commits first,
archive sees its result; a winning ownership transfer removes the old Owner's
archive authority. If archive commits first, authorized competing writes fail 409.
Account blocking that wins the lifecycle lock prevents a now-inactive actor archiving.

Authorized historical reads remain available, including Viewer-safe Project
summaries and empty unpublished milestone pages. Internal team/configuration remain
Viewer-inaccessible. Eligible-user lookup deliberately retains its existing 409
restriction. Global Users/account operations and creation of unrelated new projects
remain independent of this Project's archive status.

Work Items integration in this review adds the Projects-owned `lockForMutation`
boundary to the mutation services introduced by PR #13, PR #24 and the Bugs module.
Their existing writable READ_COMMITTED transaction acquires Users lifecycle protection,
then the Project write lock and refreshed authorization before Work Items reads/locks.
Archived state is checked under that lock, which is retained until transaction completion.
The previously documented unlocked-write race is addressed by this coordinated change;
a standalone `requireWritable` check remains insufficient for new mutation paths.
Record-specific role, fixer/verifier and transition checks still apply. Viewer publication
remains deferred; membership removal now uses the Work Items-owned unresolved-reference guard documented below.


## Personal workspace preferences — V11

GET/PATCH `/api/v1/projects/{projectId}/preferences/me` and V11 are merged into main. V11 adds normalized project_workspace_preferences, keyed by
(project_id,user_id) with a composite membership FK and ON DELETE CASCADE. Existing
migrations and rows are unchanged. Removing membership deletes settings; role or
responsibility changes retain settings but never retain unauthorized access.

Only current ACTIVE MEMBER participants (TECHNICAL_LEAD/DEVELOPER/QA_TESTER) may use
these endpoints. Owner/MANAGER/VIEWER receive 403; nonmembers and unknown projects
receive safe 404. ADMIN/PROJECT_CREATE alone do not bypass membership. Identity
comes solely from WorkSyncPrincipal. Paths require canonical UUID text in either case.
GET is read-only and returns defaults without inserting: PLANNING view/landing,
empty filters, CREATED_AT_DESC sort, NONE grouping. PATCH uses writable READ_COMMITTED,
Users lifecycle then Project row lock, refreshed Project/membership and atomic flush.
Archived GET remains authorized; archived PATCH returns 409 PROJECT_ARCHIVED.

PATCH preserves omitted properties and rejects explicit nulls, duplicate keys,
unknown properties, incorrect JSON types and empty objects. Supplied filters replace
the whole object; {} clears filters. Ordinary status and bugStatus are mutually
exclusive and must match supplied type; absent type is allowed. Priorities remain
LOW/MEDIUM/HIGH; Work Items URGENT is deliberately not exposed by this contract.

Recognized unavailable selections remain saved. Effective values are recalculated
on each authorized response: enabled LIST/BOARD resolve to their supported views. Matching responsibility overviews resolve when saved; absent preference rows use the responsibility overview. Disabled views and mismatched overview choices fall back to PLANNING. Configuration rows alone never enable capabilities. Preferences do not
execute work queries or grant record access. Supported work-list queries use a stable id ASC tie-breaker. Non-default preference sorting, priority filtering and grouping remain stored but unavailable in the current frontend list; no due-date column is invented.

VIEW_PROJECT_PREFERENCES and UPDATE_PROJECT_PREFERENCES are MEMBER-only hints;
archived projects retain only VIEW_PROJECT_PREFERENCES. Other roles receive neither.
Concurrent PATCH calls serialize on the Project lock, preserving omitted fields;
same-field updates follow transaction order and filters remain whole-object replacements.
Future membership writers must preserve lifecycle -> Project lock ordering.


## Cross-module activation and workspaces — integration review

These changes are proposed by `integration/projects-workspaces-stage1` for module-owner review. They do not authorize deployment. See [the integration guide](workspace-integration.md).
This section supersedes historical empty-default/unavailable-feature statements above.

- Additive V12 backfills all four work types for existing projects, including archived
  projects; V1–V11 are unchanged. New project transactions initialize TASK and BUG.
- Owner/Manager can change supported work types and LIST/BOARD. Overview and Planning
  are mandatory. V13 supersedes empty work-type selections: TASK/BUG cannot be removed; EPIC/STORY remain optional. Empty optional views remain valid. No implicit hierarchy.
- New work checks enabled type; disabled creation returns 409 PROJECT_WORK_TYPE_DISABLED.
  Generic BUG creation/update is rejected; specialized Bugs evidence/lifecycle is required.
  Existing authorized work may be read and completed after disabling its type.
- M3 mutations acquire V7 lifecycle protection then a fresh Project write lock inside
  their writable READ_COMMITTED transaction, before Work Item reads. The global
  lifecycle advisory lock also protects assignment-target account status. Existing
  role, membership, fixer, independent verifier and state checks remain authoritative.
- Work lists support assignedToMe/unassigned; Bug lists support assignedToMe,
  reportedByMe, verificationAssignedToMe and triageQueue. Personal selectors derive
  the user from the principal. PostgreSQL filters and counts before pagination.
- GET /projects/{projectId}/work-summary/me returns personal counts plus explicitly
  project-wide triage/unassigned coordination counts. Never label project totals as personal.
- permissions/me includes implemented M3 capabilities, respecting current responsibility,
  enabled creation types and archive state. Verification capability is only a hint;
  designated independent verifier checks still apply to every Bug.
- MEMBER-only saved preferences retain unavailable choices. No-row GET does not insert;
  its effective landing is the current responsibility overview. Explicit PLANNING is
  honored. Enabled LIST/BOARD can resolve; mismatched overviews and disabled views
  fall back to PLANNING. Owner/Manager have no persisted personal preference contract.
- Viewer delivery is UNPUBLISHED with null metrics until publication approval exists.
  Internal records/counts are never used as an unpublished client snapshot.
- Work Item/Bug query parameters listed in OpenAPI now match actual implemented
  controller parameters. Unsupported arbitrary assignee/priority/parent/milestone/view
  filters are not silently presented as implemented.


## V2 Projects core policy — local implementation, not yet merged

V13 is reserved for Projects: `V13__add_project_methodology_and_backfill_core_work_types.sql`.
Existing/new projects persist SIMPLE_TASKING. POST /projects accepts optional methodology; omission defaults
to SIMPLE_TASKING. Explicit null, unknown strings, non-string JSON and AGILE_PLANNING return sanitized
400 INVALID_PROJECT_REQUEST. The existing eight creation fields, strict validation, fresh PROJECT_CREATE
guard, READ_COMMITTED transaction and atomic Owner/MANAGER membership remain unchanged.

Authorized internal ProjectResponse includes methodology. Viewer summaries and Viewer permissions are
unchanged and omit it. Methodology is create-time/read-only: project and configuration PATCH reject it.
No new endpoint, Agile actions or configurable methodology mutation exists.

V13 adds a supported-value-constrained methodology column and only missing TASK/BUG pairs, including
archived projects. EPIC/STORY and enabled views, project status/timestamps/ownership, users/memberships,
milestones, Work Items/Bugs and history remain intact. The application validates mandatory core values
before replacing either configuration collection, including direct Java callers. Existing per-row
configuration constraints do not enforce cross-row presence against out-of-band SQL changes.

Older clients may still omit methodology on creation. Attempts to clear core types now return 400;
coordinate frontend wizard/core controls before rollout. Frontend Step 2 must use persisted methodology,
Step 3 retains mandatory TASK/BUG and optional EPIC/STORY, Step 6 configures List/Board. Existing
setup checkpoint IDs must be preserved; no server draft/finish endpoint is introduced.

No Auth, Users V7, Notifications or Work Items/Bugs implementation changes belong to this policy.
Phoebe's existing tests that disable TASK/BUG through Projects configuration require owner-coordinated
updates for the new policy; they must not be skipped or silently rewritten by Projects.

Rollout precaution: quiesce older configuration writers around V13 until the upgraded backend is
active. The cross-row core-presence policy is enforced by application writes, not a new database
trigger. An older application can read the additive schema but can again remove core settings;
application rollback does not reverse V13 or preserve the upgraded write policy.


### Approved V2 workflow refinement — local implementation

TASK status changes require the current database-backed assignee after the existing lifecycle → Project lock.
Owner, additional Manager, Technical Lead and creator identity do not override this rule. Management content/planning
edits retain existing authority; an unchanged status in a content request is not a progress change. No Task transition
was added: TODO → IN_PROGRESS → IN_REVIEW → DONE is the default UI forward path, and only existing backend-valid
returns/reopening are offered. All Project Work is monitoring; My Work offers progression for the signed-in assignee.

New EPIC/STORY records are unassigned. Non-null assignee on their creation and ordinary assignment requests return
400 INVALID_ASSIGNEE. Legacy structure assignments and status behavior remain intact; no data migration or clearing
is introduced. Story→Epic and Task→Story/Task parenting stay optional and depth-limited. Direct Task→Epic parenting
remains invalid. Task→Epic association uses the existing RELATES_TO link in a separate request. The frontend retains
the created Task ID if linking fails and retries the association only, checking for an already-persisted link first.

QA navigation omits Planning. QA Views uses only the specialized Bug API, with separate database-filtered designated
verification and own-report queues; no client-merged totals and no ordinary Task records are loaded for those Views.
This is a focused navigation/queue policy, not revocation of existing authorized internal read endpoints. QA never
receives generic Bug stage movement. Only the designated independent verifier may pass/fail a submitted fix; existing
fixer start/submit and management triage/assignment restrictions remain unchanged.

Planning presents a page-scoped organization catalog; Task/Bug Views track actual persisted records with separate
lifecycles, accurate pagination and context links. Preferences do not grant authority. Bug description preservation,
fixer eligibility changes, a management progress override and legacy assignment cleanup remain separate work.


### Approved coordinated Task planning policy

Only current ACTIVE Owner/MANAGER or MEMBER/TECHNICAL_LEAD may create official Tasks (including subtasks) and assign them. MEMBER/DEVELOPER receives neither CREATE_TASK nor ASSIGN_WORK and direct creation/assignment attempts return safe 403. Developers retain UPDATE_ASSIGNED_WORK for existing assigned Tasks and specialized Bug reporting/fixing under existing record-specific authorization. This does not delete or reassign legacy Developer-created work. Only the current Task assignee may progress it; management roles monitor others. Suggest Task is not implemented. No migration is required.

### Task-only project progress (local feature branch)

`GET /api/v1/projects/{projectId}/task-progress` returns `totalTasks` and `doneTasks`
using one database aggregate, independent of list pagination. It requires current ACTIVE
status and existing VIEW_INTERNAL_WORK authorization; Viewers are denied. ADMIN or
PROJECT_CREATE alone does not grant membership. Authorized archived reads remain available.

The denominator includes all creators' main TASK records, including unassigned and
Story-parented Tasks. Task-parented subtasks are excluded to avoid double counting.
Only DONE counts as complete. EPIC, STORY and BUG records do not contribute.
The launcher displays rounded `100 * doneTasks / totalTasks`, or “No tasks yet” for zero.
Completion percentage never changes the actual ACTIVE/ARCHIVED project lifecycle.

The launcher fetches progress only for the visible project page, with at most three
concurrent requests. Failures display unavailable rather than invented zero counts.
Viewer cards use only the safe project summary and never request internal progress.
Task records currently have no persisted due date; no overdue-task counts are fabricated.
No new migration, lifecycle transition or permission grant is introduced.


### Work hierarchy and QA Testing (current local integration)

`PATCH /api/v1/projects/{projectId}/work-items/{workItemId}/parent` changes or clears an existing Story/Task parent. The authenticated ACTIVE Owner, Manager or Technical Lead must retain `UPDATE_ASSIGNED_WORK`; Developer, QA Tester, Viewer and non-member Admin cannot use it. Supply exactly `{"parentId":"canonical-uuid"}` or `{"parentId":null}`. Unknown/duplicate fields, omitted parentId, non-string/non-null values and noncanonical UUIDs return 400. Missing or cross-project work IDs return 404; archived mutations return 409. Existing project nondisclosure and account-status checks remain authoritative.

Stories may optionally belong to an Epic; Tasks may optionally belong to a Story or an eligible root Task under the existing single-subtask-level rule. Standalone records remain supported. Self-parenting, cycles, invalid parent types and deeper Task nesting are rejected. Existing independent Task–Epic related links remain intact and are distinct from hierarchy; changing a parent does not remove those links. Parent changes do not change descriptions, assignments, work status or other history. Current-parent repetition is a no-op. No migration or new action enum is required; the existing broad action is additionally constrained by the planner role and record rules on the server.

The operation uses writable READ_COMMITTED, Users lifecycle → Project pessimistic write lock → Work Item lock. It refreshes the affected item and proposed ancestor chain after obtaining the Project lock, including when an outer transaction already holds managed entities. All current Work Items hierarchy writers use the same Project lock; future writers must preserve that boundary.

The frontend QA-only Testing page uses the existing database-paginated `GET .../work-items?type=TASK&status=DONE` API (including completed child Tasks where returned). It allows read-only inspection and specialized Bug reporting with the existing persisted `relatedWorkItemId`; it grants no Task editing or progression permissions. DONE records implementation completion, not a persisted QA pass/fail outcome. Archived projects allow historical reads but no Bug reports. Viewer remains excluded. Structured subtask Title/Description fields use the existing subtask request and persistence; no schema addition is needed.


## Project Overview — current local integration branch

GET `/api/v1/projects/{projectId}/overview` returns `project`, `milestones`, and
`workSummary` for a current ACTIVE Owner/MANAGER/MEMBER. It is implemented locally,
not yet merged. VIEWER receives 403; missing/nondisclosable projects receive safe
404. ADMIN and PROJECT_CREATE alone grant no access. Archived historical reads
remain available. Canonical UUID path text is validated locally.

The read-only service refreshes Project/membership state and delegates to the
actor-authorized Work Items summary service; it does not access M3 repositories.
All internal milestones use dueDate/id ascending order. Existing summary metrics
include structures and subtasks and must not be presented as task-only completion
or personal queue totals. Personal role queues retain their existing APIs.
No schema change or new ProjectAction is needed: VIEW_INTERNAL_WORK already
represents the same internal participant authorization. Viewer delivery publication
and membership PATCH/DELETE remain separate, unimplemented work.


## Project membership lifecycle — local integration branch

PATCH and DELETE `/api/v1/projects/{projectId}/members/{userId}` require a current
ACTIVE Owner/MANAGER and an active project. ADMIN and PROJECT_CREATE give no bypass.
Only Owner can administer an old or new MANAGER; the designated Owner is protected
with 409 and must first transfer ownership. PATCH completely replaces role and
responsibility, requiring an ACTIVE target and exactly one MEMBER responsibility.
DELETE can remove inactive participants. Canonical UUID paths, strict string enums,
unknown/duplicate properties, required roles and bodyless DELETE are validated.

Writable READ_COMMITTED acquires the existing Users lifecycle lock, Project write
lock, then affected memberships in UUID order; refreshed authorization and a fresh
scalar membership projection prevent cached role/target bypasses. Every Work Items
mutation uses the same lifecycle/Project boundary through commit.

M3-owned MembershipImpactService executes a scalar query inside that locked transaction.
Removal or incompatible role changes fail with 409 PROJECT_MEMBERSHIP_HAS_UNRESOLVED_WORK
when ordinary work is unfinished and assigned to the target, or an unresolved Bug
retains the target as fixer/assignee or designated verifier. Task execution requires
Manager/Lead/Developer; legacy assigned structures require Manager/Lead. Verification
keeps existing internal-designation and independence rules; no new QA-only rule.
DONE ordinary work, CLOSED Bugs, creators/reporters and historical actors alone do
not block removal. No reassignment, deletion of work/history, lifecycle changes or
new fixer eligibility rules are introduced. Existing assignment-to-QA eligibility
limitations remain a separate Work Items concern.

PATCH retains preferences and recalculates effective role behavior; removal cascades
only that membership's V11 personal preferences. No migration is required.
UPDATE_PROJECT_MEMBER/REMOVE_PROJECT_MEMBER are Manager capabilities; the corresponding
UPDATE_PROJECT_MANAGER/REMOVE_PROJECT_MANAGER capabilities are Owner-only. All four
are absent on archived projects. Per-target and impact checks remain authoritative.
DELETE CORS is enabled only for the existing configured origins/headers; no cookie
authentication or origin widening is introduced.

### Administrative project directory (local implementation)

`GET /api/v1/admin/projects` is a separate read-only ACTIVE ADMIN directory. It returns only
`id`, `name`, `status`, `ownerDisplayName`, `createdAt` and `membershipCount` per project,
with `content`, `page`, `size` and `totalElements`. Membership count includes all roles.
Optional `status` is ACTIVE or ARCHIVED; page defaults to 0 and size to 20 (maximum 100).
Ordering is database-level createdAt DESC, id DESC. Unsupported or duplicate parameters
and offsets above Integer.MAX_VALUE receive safe 400 responses.

The frontend All Projects page is oversight only, with no Open workspace or work-record
controls. My Projects remains membership-scoped. ADMIN and PROJECT_CREATE alone still
grant no private project detail, work, configuration or participant access. Owner names
are resolved through the Users-owned directory service; no Users repository is accessed
by Projects. No migration or data mutation is required.

### Personal appearance (local implementation, V14)

The existing GET/PATCH `/projects/{projectId}/preferences/me` remains restricted to
currently ACTIVE MEMBER participants with TECHNICAL_LEAD, DEVELOPER or QA_TESTER
responsibility. Owner, MANAGER and VIEWER remain excluded. Archived GET is allowed;
archived PATCH remains 409. Users lifecycle → Project locking is unchanged.

Additive V14 adds `card_palette` and `density` to `project_workspace_preferences`.
`cardPalette` is DEFAULT/PLAIN/OCEAN/FOREST/SUNSET; `density` is COMPACT/COMFORTABLE.
Existing rows default to DEFAULT/COMPACT and retain all old settings and timestamps.
GET defaults do not insert rows. Strict parsing rejects nulls, invalid types, unknown
enums and duplicate fields. Omitted fields are preserved. Appearance-only PATCH
creates the first row with the actor's responsibility overview as its landing page,
so saving a palette cannot unexpectedly switch project entry to Planning.

The Member UI previews palettes and density before Save, with Reset appearance
selecting DEFAULT/COMPACT for an explicit subsequent Save. Changes are personal to
one authenticated member within one project and persist across sessions/devices.
The palette affects overview cards; status colors, shared navigation and buttons
remain consistent. Density changes overview-card and desktop-row spacing. The
previous saved landing and filter controls remain supported by the backend and
existing consumers; appearance saves do not clear them. No Work Items, account,
project configuration or authorization changes are introduced. Applying V14 to
existing development or production databases requires separate rollout approval.

Additive V15 extends only the palette CHECK constraint to allow PLAIN (neutral white overview cards). Existing V14 and saved preferences remain unchanged.

### Main work list and eligible-user selection refinement

`GET /projects/{projectId}/work-items` accepts `includeSubtasks` (boolean, default true for API compatibility).
When false, database filtering excludes Task-parented Tasks before pagination and counts, preserving standalone and
Story-parented Tasks, Stories, Epics and existing Bug behavior. Frontend Planning, Views, My Assigned Tasks, role queues
and QA completed-Task testing use false; opening a work item explicitly loads children with true. Personal summary
ordinary-work counts exclude Task-parented subtasks consistently. Subtask records, descriptions, ownership, lifecycle,
authorization and direct details remain intact; this is not deletion or a new parent visibility grant.

Project eligible-user selection excludes current system ADMIN accounts in both content and count queries. It still
requires current ACTIVE status and management authority. This selection policy does not remove existing Admin
memberships, revoke explicit project access, or change the direct membership API's existing authorization policy.


## P2 authorization configuration

Backend authorization profiles, supplemental bundles, administration envelopes and audit are defined by [the P2 OpenAPI contract](openapi-authorization-p2.yaml), referenced by the main OpenAPI paths. V16 adds only authorization configuration/audit tables. P3 adds V17 lifecycle constraints and safe ownerless-state projections; existing project/work/history rows are preserved. The six-step wizard, creation authorization flow and Setup Operator delegation remain out of scope.

Organization defaults are versioned; absent or inherited project profiles follow current defaults, explicit overrides do not. Organization and optional project ceilings intersect and apply at evaluation time. Protected Owner/Viewer/category rules cannot be granted through configuration. Supplemental lifecycle is ENABLED/DISABLED/RETIRED, with no deletion. Retired bundles retain existing assignments; disabled bundles suspend them. Reactivation checks current ceilings.

Definition writes use explicit expectedRevision (0 initially) rather than an implicit last-write-wins update. Profile PUT is replacement; bundle PATCH requires the complete definition including explicit state and immutable name. Reasons are required for all administration writes. New controller validation is local, rejects unknown/null/duplicate/invalid JSON, and does not change global Jackson. Stale revisions return sanitized 412; operational-impact/lifecycle conflicts return 409.

`/permissions/me`, creation and details retain their current response shapes while their actions reflect database policy. `/permission-authority/me` separately reports scoped exercise and grant/manage metadata to internal participants; Viewer receives no such metadata. GRANT does not imply MANAGE_REVOKE or exercise. Only Owner may delegate Manager administration; no recursive delegation or self-envelope expansion. Admin identity is rechecked in Users under lifecycle serialization, not trusted from token claims. Governance history is append-only and Owner/Admin-filtered; retention duration remains a production gate.

Profile impact preview reports affected member identifiers only to authorized administrators. Ordinary permission reductions that strand unresolved operational work are rejected. Admin ceilings/defaults can revoke security authority immediately; historical data and unresolved work are retained for authorized reassignment.

P2 scope clarification: the legacy UPDATE_ASSIGNED_WORK key covers existing detail/hierarchy operations as well as progress. Manager/Lead defaults include PROJECT detail/hierarchy authority and ASSIGNED execution; Developer defaults include ASSIGNED only. PROJECT for this action covers the actor's own ASSIGNED execution, but never permits progressing somebody else's Task. Record-owned status/assignment/Bug rules remain mandatory. An ASSIGNED-only Manager profile cannot edit another participant's Task details. New split action keys remain future catalog work, not newly exposed enum values.
