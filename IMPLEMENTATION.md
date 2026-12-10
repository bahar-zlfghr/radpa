# Jira implementation handoff

Chat: 01a261a8-e021-7852-8f7d-a452b30a3a64
Branch: master-jira-connection
Baseline: 57264a7

The user explicitly waived Notion coordination for this work. Implement P0–P7 locally, verify each coherent change and commit it separately. Live Jira writes remain disabled. Human handling begins only with the explicit Start action or a configured live human status, never by viewing a ticket.

## In progress

P0: urgency and effective-content synchronization. Baseline: 81 Java tests and 23 frontend tests passed.

## Decisions pending

Acknowledgement automation, waiting timer reset policy, and confirmation of analyst-approved improvement/training with the closure checklist inside Radpa. Until answered, preserve prior restrictions.

## P0a verified

Effective Jira content is fingerprinted without storing source text. Description edits, edited/deleted replies and priority changes trigger a fresh analysis; unchanged polls do nothing. Extracted fields are rebuilt before human ownership and preserved afterwards. Urgent priorities are configurable via `radpa.jira.urgent-priorities` (demo default: Highest; deployment mapping must be reviewed). Intake always reads priority.

Validation: JiraIntakeChangesTest, JiraReadIntegrationTest and MigrationTest: 13 tests passed. No live integrations used.

## Confirmed workflow updates from this chat

- Keep explicit Start Human Handling; merely viewing or reviewing does not start it.
- Send the analyst-configured acknowledgement first, then a grounded clarification if needed. Start the calendar wait after a successful clarification POST; reset after the next clarification following a partial reply.
- Acknowledgement, improvement creation and training messages each support analyst-configurable automatic/manual modes.
- Improvement/training findings and actions are documented internally.
- Closure checklist lives in Radpa; an explicit analyst submission publishes a structured internal Jira comment, including after closure. This is a narrow human-authorized exception, not permission for automatic changes during human handling.

## P0b verified

Shared write guard checks explicit local ownership and fresh live Jira status before public comments, internal review comments and transitions. Evidence publication also checks explicit local ownership. Customer questions use verified local workflow requirements rather than a second ungrounded model call; unknown evidence is distinct from complete information. Draft freshness includes full effective source content. Ambiguous POST receipts can be reconciled against an exact public comment, with analyst identity recorded and no resend; active transition ownership remains reserved.

Validation: full Java suite after guard/readiness changes: 84 passed; after reconciliation: 12 focused Java tests passed, including SQLite/H2 migrations and uncertain delivery, and all 23 frontend tests passed. P0b changes reviewed with `git diff --check`.

## P1a verified

Confirmed acknowledgement-first sequencing is implemented for both automatic policies and analyst approval. Acknowledgement means receipt, never inferred completeness. Follow-ups are keyed by effective content so partial replies and edits can receive a new grounded request. Jira wait timers start only after a confirmed clarification POST; pending/failed sends do not start them. Fresh partial content clears the old timer; replaying the same receipt does not reset it. The local demo also resets after partial replies, following the user's new decision.

Validation: full Java suite 87 passed, followed by 19 focused tests including explicit acknowledgement-before-clarification ordering, replay suppression, stale receipt rejection and timer restart. No live writes. Next: durable webhook inbox and background coordinator.

## P1b verified

Added a bounded HMAC-SHA256 webhook endpoint, durable deduplicated inbox, leases with stale-worker protection, retry backoff and fresh issue/scope reads. Polling still reconciles missed events. Background writes require explicit opt-in and one named analyst with active read/write/publish permissions; per-analyst manual policies stay manual. Expired waits enqueue a durable remote handover, which rechecks ownership, publishes the missing-items note and checks the target state. Both automation and webhook remain disabled by default; no live Jira requests were made.

Validation: full suite exposed one obsolete mock of the old one-argument intake read; adjusted it to require the expanded metadata read. Focused webhook, intake, internal-comment and SQLite/H2 migration tests rerun. Webhook signature and replay/lease recovery covered without a live service. API reference: https://developer.atlassian.com/cloud/jira/platform/webhooks/

## P2 verified

Support and development candidates are retrieved separately, statuses rechecked, and earlier Radpa review notes excluded from historical evidence. Similarity must include a contiguous quote found in the supplied candidate; invented/paraphrased fixes are omitted unless the resolution itself is present verbatim. Questions still come only from the verified workflow, not model suggestions. Real symmetric relates-to links use Jira's actual link-type ID, verify target visibility, and claim a durable receipt before POST. Ambiguous POSTs are reconciled by reading the actual link, never blindly repeated. Stale source reviews do not publish.

Validation: 13 focused tests passed, including SQLite/H2 migrations, a synthetic real HTTP Issue Links request, no duplicates, uncertain outcome reconciliation, model schema and source evidence filtering. API references: https://developer.atlassian.com/cloud/jira/platform/rest/v3/api-group-issue-links/ and https://developer.atlassian.com/cloud/jira/platform/rest/v3/api-group-issue-link-types/

## P3 verified

Analyst-scoped dashboard filters persist on submitted searches and restore at login. Optional explicit Product/Customers custom-field IDs are checked against Jira metadata. Email settings show only the current analyst's delivery history, allow audited confirmation/abandonment of uncertain results without sending again, and validate template placeholders. Display filters do not pretend to be product authorization; existing RBAC/Jira permissions remain in effect. Existing new-ticket-only subscription semantics are documented.

Validation: full Java suite 92 passed; 9 focused preference/isolation, email and Jira-read tests passed; all 23 frontend tests passed. No source-user email or integration credentials were introduced. Next: product-scoped recurring proposals with analyst-configurable approval/automatic creation.

## P4 verified

Recurring reports are now a Java service and dashboard feature. Analyst settings control approval/automatic creation, target project/type, minimum count, time window and similarity threshold. Grouping stays within product/customer/project and is explicitly a proposed similarity finding, not a confirmed common cause. Live metadata is bounded and source scope respected; incomplete/oversized scans fail instead of creating from partial results. Proposals are persistent and user-scoped; actual task creation uses a shared receipt to prevent cross-analyst duplicates. Unknown creation is reconciled by a deterministic label and never blindly repeated. Real relates-to links and internal source notes have independent completion indicators. No raw ticket titles/descriptions are stored in proposals. Optional scheduled creation uses the explicitly enabled automation owner.

Validation: 7 focused Java tests passed (group isolation, manual/automatic mode, cross-user deduplication, unknown creation, SQLite/H2 upgrades); all 23 frontend tests passed. Defaults are configurable demo policy, not organizationally approved thresholds. Next: evidence-approved training rules and configurable internal/public guidance.

## P5 verified

Training guidance is driven only by explicit human-approved rules: product, at least two applicability terms, an exact source quote and a reviewer-authored instruction. Rule creation/revocation requires knowledge-review permission; source evidence is re-read with the connected analyst's Jira access. Missing, revoked, inaccessible or conflicting evidence cannot become an automatic educational verdict. Suggestions are persistent, support approval/automatic modes, record the evidence internally, and send a public IT Help notice only when separately enabled. Public POSTs claim a receipt first and ambiguous results can be reconciled against an exact comment without resend. Starting human handling still blocks all automatic writes. The dashboard exposes rule review and individual approve/dismiss/reconcile actions.

Validation: 8 focused Java tests passed, including absent/invented/conflicting evidence, internal-only default, explicit public opt-in, no repeat after uncertain sending and SQLite/H2 upgrades. Frontend module syntax checked. Next: closure review lifecycle, draft persistence, explicit human internal publication and recorded knowledge.

## P6 verified

Explicit Start actions record the responsible analyst. Observed open→closed transitions create one versioned checklist per closure cycle; initial closed history is not treated as a fresh closure. Drafts are owner-scoped and use optimistic versions. Reopening retains earlier answers and produces a separate checklist on the next observed closure; resolved tickets remain under human ownership after reopening. Owned pending forms appear as a resumable popup; unassigned forms require an explicit claim. Knowledge reviewers may version the required checklist items without changing existing snapshots.

Final submission validates required checks, issue summary and recorded action; an unknown cause stays empty. The recorded human result is saved as retrievable, unverified knowledge, so it does not silently become an approved automation rule. An explicit owner-authorized action publishes a structured internal comment on the matching closed JSM request. This narrow closure path does not disable normal human-ownership write guards. Unknown publication is reconciled by the durable internal marker without reposting. Polling tracked issues also detects closure outside the intake JQL. Reviews during human handling retain suggestions without triggering customer-message automation.

Validation: 12 focused Java tests passed (lifecycle replay, reopening, draft versions, ownership, required fields, unknown cause, publication idempotency, template snapshots and migrations), followed by 3 closure tests after persistence-limit checks; 25 frontend tests passed including escaping and read-only state behavior. No live Jira was contacted. Next: P7 full integration, security and visual smoke checks.

## P7 verified

Final recovery checks cover late replies before expiry delivery, reusable expiry receipts, moving-window recurring-task deduplication, definite preflight failures versus unknown POST outcomes, and closure-comment reconciliation. AI context redacts credentials and email addresses. Endpoint permission tests cover the added APIs. User-facing delivery states are localized; asynchronous popups preserve an already open form, and closure submission saves the draft first. Compose and environment examples expose opt-in controls with disabled defaults; CI runs both Java and frontend checks. See JIRA_WORKFLOWS.md for the workflow and configuration guide.

Validation: full Maven verify passed 108 tests with zero failures/errors/skips; all 26 frontend tests passed. SQLite/H2 migrations and synthetic HTTP/SMTP contracts were exercised. Compose/CI YAML parses and environment examples have no duplicate keys. An isolated local browser session verified RTL branded forms, persisted settings, resumable incomplete closure drafts and no browser warnings/errors. No live Jira, SMTP, AI or Elasticsearch integration was activated. Company-environment acceptance remains external: GitHub Codespaces access returned HTTP 403, so no master/Codespace deployment is claimed.

## Architecture and correctness follow-up

Fixed direct closure lookup beyond the first history page, added history/pending pagination and rotating pending notices, and tested resuming an old draft after 101 newer issues. Training suggestions now belong independently to each analyst while a shared public-delivery receipt prevents duplicate sends across analysts; new migrations preserve legacy SENT/POSTING outcomes and original ownership.

Extracted connected-account resolution from HTTP controllers, introduced focused Jira capability interfaces, separated HTTP transport and issue operations from the adapter, and moved closure SQL/JSON and intake-side handover SQL into dedicated repositories. Closure data records belong to the domain package. Constructor injection makes the main intake dependencies explicit. Delivery diagnostics record operation, outcome, status and exception type without raw exception messages, remote response bodies, credentials or ticket contents. Unknown outcomes still require reconciliation. Affected services use consistent google-java-format 1.24.0 formatting.

Validation: full Maven verify passed 113 tests (zero failures/errors/skips), all 28 frontend tests passed, executable JAR built, and git diff --check passed. Tests include legacy migration, multiple analysts sharing an uncertain delivery, resuming old drafts, pending/history pagination, session boundaries and safe diagnostics. Intermediate GitHub CI for 7d45019 passed; final CI is tracked on PR #6. No live Jira was activated, master was not merged and no deployment is claimed. See REFACTOR_PLAN.md and JIRA_WORKFLOWS.md.

## Pending closure permission correction

The new GET /api/jira-closure/pending route was omitted from PermissionCatalog and therefore failed closed with 403 even for JIRA_READ holders. Added its exact GET mapping to JIRA_READ; no user permissions or unknown-route defaults were broadened. Reproduced 200-expected/403-actual first; all five dynamic RBAC integration tests now pass, covering the query offset, unauthenticated access, permission revocation in an existing session, unsupported POST and unknown closure routes. A running instance must load this updated code; adding permissions alone does not repair the missing mapping.
