# Local architecture improvement

Branch: master-improvement. User explicitly requests local commits only: no push, merge, deployment or live integration changes.

1. Introduce a typed delivery result and an injected transport boundary for confirmed, rejected and unknown writes. Migrate link, improvement, training and closure write handling while preserving durable receipts and unknown-outcome reconciliation.
2. Replace closure lifecycle strings in the use case with explicit states and permitted transitions, preserving REST/DB representations and optimistic SQL checks.
3. Extract Jira intake and demo administration from RadpaService. Preserve transaction boundaries, ownership rules, deadline semantics and the existing API facade.
4. Verify focused regressions after each stage, commit each stage locally, then run Java/frontend acceptance checks. No external acceptance or deployment is claimed.

This iteration targets the three highest-impact changes from the review. PostgreSQL/multiple-instance deployment is deferred until required. Broader frontend decomposition and other repositories remain separate follow-up work.

Stage 1 verified: 18 focused tests passed. DeliveryExecutor keeps transport exception classification out of link, improvement, training-public and closure-publication use cases. 408, 5xx, missing confirmation and unclassified exceptions remain Unknown; generic validation/parse exceptions cannot authorize retry. Database receipt mutations occur outside the remote-write supplier. No live integrations used.
Stage 2 verified: 13 closure/state/RBAC tests passed. ClosureReviewState defines allowed transitions, preserves existing enum-name JSON and SQL values, and prevents draft editing after submission/reopening. Optimistic SQL conditions remain the concurrency authority; unknown publication cannot transition to a retry automatically.
Stage 3 verified: 25 intake/API/migration/deadline tests passed. RadpaService remains the compatible API facade; JiraIntakeService owns synchronization/clarification confirmation, TicketDeadlines owns expiration/outbox enqueue, DemoAdministration owns synthetic seed/reset/time advance, and JiraSourceCache owns ephemeral titles. A real Spring transaction test confirms outbox failure rolls back deadline state; a Unicode regression preserves safe truncation.

Final verification: full offline Maven verify passed 121 tests with zero failures/errors/skips; all 32 frontend tests passed; executable JAR built and git diff --check passed. Changes are local commits on master-improvement only. No push, merge, CI trigger, deployment or live Jira action was performed.

Compatibility: public endpoint paths and method signatures remain; closure state names retain their JSON/SQL representation and require no data migration. A definite closure-publication rejection now becomes a controlled conflict response after restoring SUBMITTED; an unknown outcome remains PUBLISHING and permits reconciliation only. Training-public rejections remain visible as REJECTED without propagating transport exceptions. Read-side Jira access and legacy customer-message delivery are outside this iteration's new executor boundary.

Follow-up completed: the five additional improvements (API permission coverage, validated typed processing settings, processing health, training/recurring repositories and frontend feature modules) are documented in IMPROVEMENT_FOLLOWUP.md. Current verification is 202 Java and 42 frontend tests; earlier counts above describe the prior iteration. All follow-up commits remain local on master-improvement.
