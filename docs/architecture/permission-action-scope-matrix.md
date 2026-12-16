# WorkSync permission action/scope matrix

Status: PROPOSED shared technical contract. Approved D01–D19 product rules remain authoritative. Phoebe must review Work Items/Bugs mappings; the frontend developer must review capability consumption. No permissions are changed by this document.

## Model

Keep core categories MANAGER/MEMBER/VIEWER and Member responsibilities. Owner is protected governance, not an editable bundle. Organization defaults are versioned; project profiles explicitly inherit or override them. Supplemental bundles add bounded action/scope pairs to one eligible membership without changing its category.

Permission identifiers are code-owned and map to implemented service operations. Database rows cannot invent operations. New setup/governance identifiers become available only when their endpoints are implemented.

## Exercise, grant, manage/revoke

| Authority | Meaning | Boundary |
|---|---|---|
| Exercise | Perform action within scope | Does not imply grant or manage |
| Grant | Assign approved profile/bundle to eligible recipients | Cannot edit its definition or recursively delegate administration implicitly |
| Manage/revoke | Edit specified definitions/assignments or revoke them | Cannot enlarge the actor's own administration envelope |

All three are bounded by current Admin limits and protected invariants. A Project-scoped grant is never a cross-project grant. Owner self-exercise additions fit the defined Owner envelope; they cannot expand their own grant/manage envelope. Setup Operators cannot rewrite profiles or promote themselves, including equivalent authority through indirect assignments.

## Scope definitions

- Own: authenticated user's explicitly defined personal resource, initially profile/preferences. Creator identity alone grants no work-record authority.
- Assigned: current authoritative assignee/fixer/verifier relationship required by the operation. Designated verification also requires independence and valid lifecycle.
- Project: requested project only, with eligible current participation and contextual restrictions.
- System governance and temporary setup are separate authorization paths, not additional configurable record scopes.
- No Team scope. Do not expose invalid action/scope combinations.

## Proposed catalog mapping

Existing keys below come from `projects/entity/ProjectAction.java`; PROPOSED split keys describe existing backend operations and need Phoebe's approval before use.

| Operation | Key / proposed refinement | Scope | Mandatory conditions |
|---|---|---|---|
| Own profile read/update | Users-owned catalog key, PROPOSED | Own | Principal identity; existing account/profile endpoint rules |
| Approve/reject/block accounts | Protected Users governance | Not project-configurable | Current Admin; existing lifecycle/last-admin protections |
| Creation authority administration | New protected Users governance | Not project-configurable | Current Admin; audited changes |
| Project view | VIEW_PROJECT | Project | Internal or Viewer-safe projection chosen by protected classification |
| Team/eligible users | VIEW_PROJECT_TEAM / SELECT_ELIGIBLE_USERS | Project | Internal/management defaults; setup has dedicated restricted lookup |
| Edit project details | UPDATE_PROJECT_DETAILS | Project | ACTIVE; effective exercise grant |
| Configuration | VIEW_PROJECT_CONFIGURATION / UPDATE_PROJECT_CONFIGURATION | Project | Internal reads; ACTIVE writes; core work types preserved |
| Milestones | VIEW_PROJECT_MILESTONES / CREATE_PROJECT_MILESTONE / UPDATE_PROJECT_MILESTONE | Project | Internal reads; ACTIVE writes; terminal ACHIEVED lifecycle |
| Personal preferences | VIEW_PROJECT_PREFERENCES / UPDATE_PROJECT_PREFERENCES | Own | MEMBER contract; own row; archived authorized reads only |
| Ordinary membership | ADD/UPDATE/REMOVE_PROJECT_MEMBER | Project | Target eligibility, protected ownership, operational-impact check |
| Manager membership | ADD/UPDATE/REMOVE_PROJECT_MANAGER | Project administration | Elevated rules; pending operator appointment follows D13, not per-appointment approval |
| Ownership | Existing TRANSFER_PROJECT_OWNERSHIP replaced by protected Admin path | Not distributable | Admin-only appointment/transfer; Manager FK |
| Archive | ARCHIVE_PROJECT | Protected Owner | ACTIVE; restricted reasoned Admin governance override separate |
| Internal work read | VIEW_INTERNAL_WORK | Project / Assigned where query supports | Current internal membership; scope filtered before pagination/count |
| Delivery | VIEW_DELIVERY | Project, safe projection only | Publication restrictions; enum existence does not authorize unpublished content |
| Create structures/tasks | CREATE_EPIC / CREATE_STORY / CREATE_TASK | Project | Enabled type; hierarchy; existing creator/target eligibility |
| Create subtask | CREATE_TASK operation | Project | Existing TASK hierarchy/depth and validation |
| Edit work details | UPDATE_WORK_DETAILS, PROPOSED split | Assigned / Project where supported | Existing record-specific rules; no status authority implied |
| Progress Task | PROGRESS_ASSIGNED_TASK, PROPOSED split | Assigned | Current assignee; valid existing transition; ACTIVE |
| Assign/reassign | ASSIGN_WORK | Project | Eligible target; no implicit ability to progress target's work |
| Change parent | CHANGE_WORK_PARENT, PROPOSED explicit key | Project | Same-project valid hierarchy, no cycles, existing limits |
| Manage/read links | MANAGE_WORK_LINKS, PROPOSED split; reads follow work access | Project | Existing link types, project isolation and record rules; assigned-scope actors must be assigned to both linked items, while project-scope grants retain project-wide link management |
| Report Bug | REPORT_BUG | Project | Specialized Bugs API, required evidence, enabled BUG |
| Bug read/history/queues | VIEW_INTERNAL_WORK compatibility; explicit Bug read key may follow reviewed mapping | Project / Assigned | Fixer/verifier query meaning explicit; accurate totals |
| Triage | TRIAGE_BUG | Project | Existing outcome/reason/duplicate and lifecycle checks |
| Assign Bug fixer | ASSIGN_WORK compatibility | Project | Existing fixer eligibility and verifier separation |
| Start/submit fix | START_ASSIGNED_BUG / SUBMIT_ASSIGNED_BUG_FIX, PROPOSED splits | Assigned | Current eligible fixer; valid Bug state and evidence |
| Designate verifier | DESIGNATE_BUG_VERIFIER | Project | Existing candidate restrictions and independent verifier |
| Verify | VERIFY_DESIGNATED_BUG | Assigned plus designation | Current verifier; not fixer; valid attempt/lifecycle |
| Setup operations | New setup catalog, PROPOSED | Temporary project-bound | Current operator, PENDING_SETUP, current restrictions and revision |

UPDATE_ASSIGNED_WORK remains a compatibility key until reviewed operations have precise replacements. Never allow a generic detail-update permission to bypass assignee-only status progression. No generic Bug/Task delete/archive, arbitrary transition, or unimplemented action is proposed.

## Evaluation

Authenticate; load current ACTIVE account; resolve resource inside project; choose protected governance/setup/normal path; enforce lifecycle; resolve current profile and enabled assigned bundles; intersect with live Admin ceiling; enforce audience and module constraints; default deny.

Union exact action/scope pairs. Do not combine one bundle's action with another bundle's wider scope. No configurable explicit-deny engine initially. Query scope applies before database pagination and totals. Frontend capability responses are hints, never enforcement.

## Review acceptance

Every catalog entry must link to controller/service/record constraint and tests before P1 signoff. Key files: `ProjectCapabilities`, `DefaultProjectAccessService`, `ProjectMembershipService`, `WorkItemServiceImpl`, `WorkItemAssignmentService`, `WorkItemRelationshipService`, `BugService`, `BugTriageService`, `BugVerificationService`, `MembershipImpactService`, and `PersonalWorkQueueService`.

## Current P1 coordination status

The user confirmed contributor agreement and authorized P1 only. See the [recorded P1 compatibility contract](authorization-responsibilities-and-gates.md#p0-closure-and-p1-coordination-record--16-december-2026). It supersedes the earlier P0-only gate wording for migration-free P1 work. Migration reservations remain unconfirmed; future schema changes and later API/lifecycle cutovers remain gated. No future operation is enabled by this record.

## P2 coordination — 16 December 2026

User confirmation: Phoebe agreed to reserve **V16 for Kelvin P2 authorization**. V16 is RESERVED exclusively for this phase. V17 and V18 remain UNRESERVED. P1 acceptance is approved. P2 is authorized; P3–P7, lifecycle/ownership cutover and wizard changes remain prohibited. Existing lifecycle-to-Project lock ordering applies.

## P3 coordination — current

User-provided confirmation: Phoebe explicitly confirmed Flyway **V17 is available and reserved for Kelvin's P3 lifecycle migration**. V17 is reserved exclusively for approved project lifecycle and ownership changes; V18 remains UNRESERVED. P3 is authorized within its approved scope. No setup wizard, creation authorization flow or Setup Operator delegation is included.

## P4 coordination — 16 December 2026

User-provided confirmation: Phoebe confirmed Flyway **V18 is reserved for Kelvin's P4 project creation authorization and server-owned setup work**. V18 is RESERVED exclusively for P4. Kelvin authorized implementation against the baseline in [P4 creation and setup API contract](p4-creation-setup-api-contract.md); D01–D19 remains unchanged. This does not claim Phoebe or frontend approval; report any Auth/Work Items/Bugs changes and frontend integration requirements. P5–P7 and wizard redesign remain out of scope.
