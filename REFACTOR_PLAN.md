# Jira maintainability and correctness follow-up

Scope: preserve agreed workflows and disabled live integrations. Notion coordination is waived by the user. Work on master-jira-connection; commit and push each verified stage.

1. Fix closure retrieval beyond the first page; add bounded pagination, pending-only notices and regression coverage.
2. Isolate analyst training proposals with a shared durable public-delivery receipt; preserve legacy outcomes and test multiple analysts and ambiguous sends.
3. Extract the connected-account resolver from HTTP controllers; constructor-inject assistance dependencies and test session boundaries.
4. Introduce small Jira capability contracts for closure, evidence, training and improvement workflows; keep HTTP behavior in the adapter.
5. Extract closure persistence, format affected code, and make remote failure diagnostics observable without storing exception messages or ticket contents.
6. Run full Java/frontend verification, update delivery evidence and push the final documentation. Real Jira acceptance and deployment remain separately pending.

Acceptance: old drafts remain actionable; analysts do not block one another or duplicate public guidance; controllers do not depend on controllers; application use cases depend on Jira capability interfaces; SQL lifecycle operations have a dedicated persistence owner; unknown writes are never blindly resent. Every stage has a separate commit and push.

Progress:
- Stage 1: committed 6ad0b18 and pushed; 10 Java tests and 26 frontend tests passed.
- Stage 2: separate analyst proposals, shared public-delivery receipt, preserved legacy unknown outcomes; 10 focused training/migration tests passed (SQLite and H2).
- Stage 3: connected Jira account resolution extracted from controllers; session key preserved, assistance uses constructor injection. Nine connection, callback, cookie, message-flow and RBAC tests passed.
- Stage 4: closure, training, evidence, improvement, review and link use cases now accept capability interfaces rather than the concrete Atlassian adapter. Shared evidence DTOs belong to those contracts. Sixteen focused workflow tests passed.
- Stage 5a: closure SQL/JSON moved to JiraClosureReviewRepository; immutable review data moved to the domain package. Service retains lifecycle policy and transaction boundaries. Ten closure/RBAC tests passed; affected files formatted with google-java-format 1.24.0.
- Stage 5b: HTTP authentication/timeouts/error mapping extracted to JiraHttpTransport; improvement creation and real issue links extracted to JiraIssueOperations. The session-specific adapter retains ownership guards. Ten synthetic HTTP contract tests passed.
- Stage 5c: remote write failures now emit structured operation/outcome/status/type diagnostics without exception messages or response bodies; ambiguous-write receipts remain unchanged. Fifteen focused delivery/workflow tests passed, including a sensitive-message redaction check. Assistance services, capability contracts and connection controllers formatted consistently.
- Stage 5d: RadpaService dependencies are constructor-injected; intake-side handover SQL moved to JiraHandoverOutboxRepository. A Spring proxy incompatibility in the new repository was caught and corrected before commit. Full Maven verify passed 113 tests with zero failures/errors/skips.
- Stage 6: strengthened the old-draft regression to resume a genuinely pending draft after 101 newer issues. Pending notices also paginate and rotate pages, preventing a backlog of 100 forms from hiding later drafts. Full Maven verify: 113 passed, zero failures/errors/skips; frontend: 28 passed. Executable JAR built successfully. All stages committed/pushed independently; PR #6 tracks final CI.

Scope boundaries: this is a focused refactor, not a rewrite of all domain entities or the legacy frontend. Existing public REST payloads and active workflow policies are preserved. No live integrations were enabled, no master merge performed, and no deployment claimed. Company Jira compatibility and acceptance still require the approved test environment.
