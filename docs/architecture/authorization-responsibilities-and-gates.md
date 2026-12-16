# WorkSync implementation responsibilities and acceptance gates

Status: P0 preparation only. P1–P7 require separate implementation authorization. Proposed APIs/catalog changes remain subject to Phoebe/frontend review; no coordination messages or migration reservations are implied by this document.

## Module ownership

| Owner | Responsibilities |
|---|---|
| Kelvin — Users/Projects | Structured creation authority, current account service boundary, profiles/ceilings/bundles, project evaluator, ownership/setup/lifecycle, governance audit, owned migrations |
| Phoebe — Auth/Work Items/Bugs | Review scoped operation mapping, authentication compatibility, contextual enforcement, eligibility/impact and existing work/Bug lifecycle preservation |
| Frontend developer | Capability consumption, Admin governance UI, six-step server recovery, permission administration, role-specific routing and tests |
| Shared | OpenAPI/DTO compatibility, migration reservation, transaction contract, client cutover and combined acceptance |

Notifications stays responsible for delivery. Optional Owner notification cannot block activation; do not add an event broker or notification feature in P0.

## Agreed locking direction and proposed integration details

Approved direction: writable READ_COMMITTED; Users lifecycle lock before Project pessimistic lock; refresh account/project/membership authority; hold locks through outer commit. Preserve existing MANDATORY cross-module write guards.

Existing Project mutation order extends to: Users lifecycle -> Project -> setup/membership/profile/assignment rows -> Work Item/Bug rows. Creation without an existing project: Users lifecycle -> creation authorization -> new Project/setup/receipt. Deterministic ordering applies to multiple rows/projects. Exact row-lock/repository implementation and cross-module API signatures are PROPOSED pending Kelvin/Phoebe review.

Global ceilings/default changes must serialize with dependent decisions without reversing lock order. Initially reuse lifecycle serialization; do not introduce independent locks in reverse order. Reads have explicit current-authorization semantics; writes must not authorize in a short transaction and mutate later.

Linearization: an authorized write holding governing locks may complete before revocation; revocation committed first prevents later writes. No promise of retroactively cancelling a committed operation. Avoid stale managed entities/claims/capabilities.

Activation/cancellation/reassignment/profile edits are revision-checked under locks. Consumption, creation and audit are atomic. Governance mutation/audit failures roll back together. No external notification is part of the critical database transaction.

## Dependency order

| Package | Deliverable | Dependencies |
|---|---|---|
| P0 | Preservation, baseline, migration coordination and proposed contracts | Current phase |
| P1 | Catalog/evaluator and compatibility profiles | Recorded P0 coordination and implementation authorization |
| P2 | Profiles/bundles, ceilings, administration and audit | P1 |
| P3 | Lifecycle-compatible access and ownership schema | P1; compatible readers/writers before state enablement |
| P4 | Creation authority/server setup/activation/cancellation | P2/P3 |
| P5 | Admin governance and six-step frontend | P4 contracts |
| P6 | Dynamic UI and contextual module integration | P2/P5; scoped enforcement validated before exposure |
| P7 | Combined migration/security/browser verification | All packages |

Build shared authorization before relying on it. Preserve original branches/worktrees/backups. No application/schema changes in this documentation phase.

## Acceptance gates

| Gate | Required evidence |
|---|---|
| G1 Compatibility | Existing category/responsibility action matrices; evaluator/capability parity; no extra authority |
| G2 Dynamic authority | Inheritance/override; bounded individual grants; exact scoped union; ceilings; self/indirect escalation; disable/retire; no recursive delegation |
| G3 Lifecycle/database | Ownerless pending allowed; ACTIVE/ARCHIVED Owner FK enforced; pending/cancelled normal writes denied; safe historical reads |
| G4 Creation/setup | One-time race/replay/payload mismatch/failure; Full/Limited direct HTTP checks; revoked operator; Manager defaults/restrictions; self-promotion; activation/cancellation races |
| G5 Work/Bugs | Assignee-only Task progress; hierarchy; eligible fixer; independent verifier; optional type rules; scope before pagination/totals; impact assessment |
| G6 Migration | Fresh and populated V15-to-target rehearsal; unchanged prior migrations; all users/memberships/ownership/configuration/milestones/work/history preserved; Hibernate validation |
| G7 Frontend | Real authenticated roles; limited creator; nonmember operator; six-step recovery; no duplicates; stale revisions; Viewer privacy; correct post-activation landing |
| G8 Combined | Full Maven, frontend assertions/release publish/browser acceptance, OpenAPI references/operation IDs/action parity, diff and secret hygiene |

Use disposable PostgreSQL and isolated services/accounts only unless separately authorized. Do not run tests against normal development/production data. Tests are planned, not executed in P0.

Existing test anchors: ProjectCreation/Permission/Ownership/Membership/Team/Archive/Configuration integration tests, ProjectCorePolicyMigrationIntegrationTests, WorkItemWorkflowPolicyIntegrationTests, WorkItemParentIntegrationTests, ConfigurationWorkQueuesIntegrationTests, frontend.DemoTests and browser suites.

New tests should cover creation authorizations, operator/setup lifecycle, profile/bundle administration, Admin ownership governance, audit filtering and populated architecture migration. Include delayed/stale requests, cached entities, cross-project IDs, concurrent ceiling reductions and role edits, archive/setup races, SQL constraint bypass attempts and transaction rollback.

## Outstanding P0 coordination

1. Record contributor reservation of migration versions; V16–V18 are candidates only.
2. Phoebe reviews endpoint/action/context matrix and precise splits of UPDATE_ASSIGNED_WORK.
3. Frontend developer reviews scoped capability DTOs, revision handling and creation/ownership cutover.
4. Record global-policy versus project-write lock protocol and operational-impact interface changes.
5. Agree reviewed OpenAPI updates and compatibility release sequencing before implementation.

No approved product decisions need reopening. Audit retention duration must be finalized before production, not before local P1 work.

## P1 recommendation

NO-GO while the coordination items above remain unrecorded. Completion of P0 documents does not authorize implementation. Once contracts/allocation are recorded and the user separately authorizes P1, begin only the compatibility authorization foundation, not lifecycle or wizard changes.

## P0 closure and P1 coordination record — 16 December 2026

The user confirmed that Phoebe and the frontend developer reviewed and agreed to the P0 architecture and authorized P1 only. This records that confirmation; no messages were sent on their behalf. The existing lifecycle -> Project -> membership/work-record locking contract is retained unchanged. P1 has no schema migration, new HTTP fields/routes, ownership cutover or frontend change. Candidate migration versions remain UNRESERVED and must be confirmed before later schema work.

P1 uses code-owned compatibility defaults rather than persisted configurable profiles. Existing `ProjectAction`, `ProjectAccessService.requireAction` and public response shapes remain compatible. `requireScopedAction` is a new trusted in-process contract: callers first acquire existing mutation locks for writes, resolve current project-scoped record context, and retain assignee/feature/hierarchy/Bug constraints. Its resource subject means own user for OWN and current assigned/designated user for ASSIGNED. It grants EXERCISE only; GRANT and MANAGE_REVOKE are modeled but denied by this foundation. No supplemental/configuration administration is enabled.

`ProjectCapabilities` and `DefaultProjectAccessService` now share the compatibility policy in `projects/authorization/ProjectAuthorization`. Current Owner transfer and all current access outcomes remain unchanged during P1, despite the eventual D12 cutover. Legacy delivery eligibility remains separately enforced by publication-safe endpoint responses and is not newly advertised. Scoped grants are not added to HTTP responses in P1. Future split action identifiers and future governance endpoints in this package are not implemented by P1.

A frozen pre-P1 capability oracle and role/action/scope tests verify compatibility independently. PostgreSQL integration verification remains a completion gate; Docker/server availability must not be bypassed by using the normal development database. P2 needs separate authorization, confirmed migration reservation, and successful P1 integration evidence.

### P1 verification recorded

Final database-free Maven test selection: ProjectAuthorizationTests (66), ProjectAccessServiceTests (75), ProjectServiceTests (2), ProjectTeamServiceTests (5), ProjectValidationTests (10), ProjectCorePolicyTests (6), WorkItemControllerTests (7): **171 tests, zero failures/errors/skips**. Production and test sources compiled on Java 21. Frozen capability comparison covers all actions, valid categories/responsibilities/ownership, both project states and 16 work-type combinations.

One PostgreSQL integration regression was added to ProjectPermissionIntegrationTests for scoped record identity and current database responsibility changes. It has not been executed: Docker daemon is unavailable and installed local PostgreSQL client tools do not include a server executable. No normal database or service was used. Full Maven/PostgreSQL verification is not claimed. At that initial run, P1 acceptance was NOT PASSED pending isolated integration verification. The blocker was subsequently resolved as recorded below; P2 remains separately gated. Existing Mockito agent/unchecked-test compiler warnings remain nonblocking.

### P1 PostgreSQL acceptance completed — 16 December 2026

Root cause: the installed Docker Desktop runtime was stopped, leaving no Docker socket; local libpq tools lacked a PostgreSQL server executable. The repository has no Testcontainers dependency or separate integration Maven profile: Spring test profile uses TEST_DB_URL/USER/PASSWORD and Java 21, matching CI PostgreSQL 17. Started existing Docker Desktop without installation/settings changes. Used cached postgres:17, a unique container/network, an automatically assigned loopback-only port, tmpfs database storage and generated private test credentials. PostgreSQL max_connections=100; Hikari test pool maximum=4/minimum-idle=0. Source was copied to a private isolated verification directory; normal services/databases were not used.

Executed:

- `./mvnw --batch-mode -o -Dtest=ProjectPermissionIntegrationTests test`: **23 passed, zero failures/errors/skips**, including scoped record identity and fresh database responsibility regression.
- `./mvnw --batch-mode -o clean verify`: **1,296 passed, zero failures/errors/skips**, including Projects, Work Items/Bugs, Users/Auth, migration and notification regressions under the repository's normal test exclusions.
- Flyway V1 and V3–V15 all successful; Hibernate validation/application test contexts initialized successfully. Core-policy fresh/populated migration regressions passed. No migration was added or modified. No connection exhaustion or P1 production/test correction was required.

Private evidence: `/private/tmp/worksync-p1-verification/ee82417de80a` (class-level JSON, Maven logs, Flyway history). Generated credential file removed after verification; only the unique P1 container/network/tmpfs was cleaned up. Existing 13 contributor file fingerprints remain unchanged. Existing Mockito dynamic-agent and unchecked-test compiler warnings are nonblocking.

**P1 acceptance: PASS.** Database-backed compatibility, protected membership/Viewer boundaries and current-account authorization are preserved by the tested foundation. This is not proof of later dynamic administration/setup functionality, which remains unimplemented. P2 has not begun and still requires separate authorization and confirmed migration reservations before any schema work.

## P2 coordination — 16 December 2026

User confirmation: Phoebe agreed to reserve **V16 for Kelvin P2 authorization**. V16 is RESERVED exclusively for this phase. V17 and V18 remain UNRESERVED. P1 acceptance is approved. P2 is authorized; P3–P7, lifecycle/ownership cutover and wizard changes remain prohibited. Existing lifecycle-to-Project lock ordering applies.

## P3 coordination — current

User-provided confirmation: Phoebe explicitly confirmed Flyway **V17 is available and reserved for Kelvin's P3 lifecycle migration**. V17 is reserved exclusively for the approved project lifecycle and ownership changes; V18 remains UNRESERVED. P3 is authorized within its approved scope. P4–P7, the setup wizard, creation authorization flow, Setup Operator delegation, commit, push and deployment remain out of scope.

## P4 coordination — 16 December 2026

User-provided confirmation: Phoebe confirmed Flyway **V18 is reserved for Kelvin's P4 project creation authorization and server-owned setup work**. V18 is RESERVED exclusively for P4. The user authorized P4 within the stated scope; P5–P7, frontend wizard redesign, commit, push and deployment remain unauthorized. The reservation does not itself approve proposed routes, DTOs, revision mechanics or compatibility behavior; cross-module/shared review remains required before those contracts are implemented.

### P4 technical contract review — current

The exact P4 technical baseline is recorded in [P4 creation and setup API contract](p4-creation-setup-api-contract.md) and authorized by Kelvin for implementation. Phoebe and the frontend developer have not personally approved it; provide complete affected-module and frontend integration reports without attributing approval. V18 may be implemented additively under this authorization. Keep the wizard redesign and unrelated P5–P7 work out of scope; D01–D19 and P4 scope remain authoritative.
