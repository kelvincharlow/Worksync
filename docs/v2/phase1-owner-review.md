# V2 Phase 1 — coordinated review status

> Historical milestone package. See [latest integration review](latest-integration-review.md) for the consolidated 4 December 2026 scope, current policy and review gates. Earlier test totals below describe their original runs.
Updated 3 December 2026. Baseline: origin/main `4d0a0748fa6942608157b85a5bad7db20727ff8a`. The Projects V2 policy and frontend integration are implemented locally and verified together on `integration/v2-frontend-projects`. They are not committed, merged or deployed.

## Module review packages

- [Kelvin — Projects/V13/contracts](kelvin-review.md)
- [Phoebe — test-only compatibility and deferred behavior proposals](phoebe-review.md)
- [Frontend developer — completed screens and workflows](frontend-review.md)

## Completed implementation and evidence

- V13 explicitly reserved and implemented: Simple Tasking persists; TASK/BUG are mandatory; EPIC/STORY remain optional; existing views/history/archive status are preserved.
- Six-step wizard: Basics, Methodology, Work Structure, Team Members, Review, Views and Launch. All eight fields, account-bound checkpoints, server state and no-duplicate recovery are retained.
- Planning organizes work; Views provides database-filtered All Project Work/My Work using enabled List/Board. Owner/Manager/Lead personal assignments, real responsibility workspaces, specialized Bugs and Viewer privacy are preserved.
- Full Maven: 1,059 passed with zero failures/errors/skips. Projects/Users: 820 included. Work Items: 112 included, with 16 policy-compatible cases in Phoebe's test-only file. Explicit fresh/populated migration rerun: two passed.
- Frontend assertions: 174 passed. Browser: 104 existing scenarios plus five additional real authenticated role checks, 109 total. Release build/publish, OpenAPI 3.0.3, 526 references, 60 unique operation IDs, 26-action parity and diff hygiene passed.
- Serial combined acceptance did not reproduce the earlier logout-dialog timeout. Keyboard/mobile checks and 19 combined screenshots are review evidence, not a full accessibility certification.
- Normal development/production databases and services were not changed. Synthetic test records remained only in disposable infrastructure.

## Remaining review gates and proposed order

1. Kelvin reviews Projects/V13/shared contracts. Phoebe reviews the exact Work Items test-only patch; her production module is unchanged.
2. Frontend developer reviews the completed screens, navigation, recovery and backend dependency. Refresh/recheck main and migration allocation before publication or merge.
3. After separate publication approval, backend PR targets main first. Merge only after owner reviews and green CI.
4. Prepare the frontend publication branch from updated main containing the reviewed backend contract, then review its frontend-only PR. This avoids duplicating backend changes in its diff.
5. Any database/service activation needs separate approval, backup and migration rehearsal. No deployments, commits, pushes, PR creation or merges are authorized by this preparation document.

## Deferred boundaries

Phoebe's description-preservation/null semantics and executable Bug fixer eligibility corrections are not implemented. Preserve existing independent verification, reporter/fixer policy, Epic/Story assignment and ordinary Task transitions until owner agreement. Large-project hierarchy queries, changed Bug aggregate semantics, membership PATCH/DELETE, Task–milestone association, Viewer publication, Agile/Sprints/Calendar/Timeline and unsupported preferences remain separate decisions.
