# Complete improvement follow-up

Branch master-improvement; local commits only. No push, merge, deployment or live integration activation.

1. Enumerate registered Spring API routes and enforce explicit permission mapping with real-filter allow/deny/anonymous regression checks.
2. Bind and validate integration settings as typed configuration; reject incomplete enabled automation/webhooks and clearly report dynamic owner permission problems.
3. Add a permission-protected processing-health API and dashboard card with last successful intake, backlog and ambiguous delivery counts; no source content or secrets.
4. Move training and recurring-proposal SQL/JSON into dedicated repositories without changing ownership, receipts or REST payloads.
5. Split main frontend behavior into feature modules through explicit helper dependencies; preserve branding and workflows.

Each section receives focused verification and its own local commit; full Java/frontend checks run at completion.

Stage 1: the registered-route suite passes 75 checks, including explicit permission coverage for every API mapping, anonymous/denied/allowed real-filter execution, secondary Jira permission and fail-closed unknown routes. Dynamic ticket actions are explicitly constrained in the route and each supported action is checked. Existing five RBAC integration checks and five legacy filter checks were also exercised during development. Public route exemptions are method-specific.
Stage 2: 91 focused checks passed. JiraProcessingProperties preserves environment keys, validates enabled intake/webhook/automation requirements without printing secrets, and is consumed by intake, webhook, handover and automation components. Disabled demo mode needs no external credentials. Runtime owner/account permissions are checked dynamically through readiness codes rather than being cached at startup.

Stage 3: 85 focused Java checks passed, including the expanded route suite, processing health, migration and internal-comment regression checks. Three new frontend health checks passed with the existing suite. Health reports checkpoints, runtime automation readiness and queue/uncertain-delivery counts without ticket content or connection secrets. Checkpoint failures cannot trigger remote-write retries.

Stage 4: 83 focused checks passed (training, recurring proposals and registered API routes). Three repositories now own SQL/JSON for training suggestions, training rules and recurring proposals. Shared domain records keep dependencies directed toward the domain. Shared delivery claims, owner scoping, legacy identifiers and reconciliation behavior are preserved. Paired recurring receipt/proposal updates are transactional; Jira calls stay outside database transactions.

Stage 5: feature factories now own knowledge/evaluation state, access administration, settings/email dialogs and Jira list/options/cursor processing. Helpers and live state readers are explicit dependencies. The main app remains the route/workspace coordinator and shrank by about 400 lines. Seven new behavior checks cover fresh state/permissions, evidence/version preservation, held-out evaluations, permission-scoped directory loads, failed form recovery, email filters and obsolete Jira responses. The role editor also displays PROCESSING_READ and falls back to a visible group for future catalog permissions, preserving checked permissions during edits.

Final verification: offline Maven verify passed 202 Java tests with zero failures/errors/skips and built the executable JAR. All 42 frontend tests passed. A final package rebuild includes the role-editor correction. Local browser verification used a separate temporary SQLite database, loopback port 58783 and disabled integrations: login, health card, knowledge search, evaluation dialog, users/roles search, processing permission and email settings dialog worked. No JavaScript warnings/errors were observed; viewport width and document scroll width were both 714 px. The temporary server and browser tab were stopped/closed. No live Jira request or write, push, merge, CI or deployment was performed.

Operational notes:
- GET /api/processing/health requires PROCESSING_READ. SQLite V20 / H2 V24 grant it to existing SYSTEM_ADMIN and OPERATOR roles; custom roles can opt in using the role editor. This endpoint reports counters and processing timestamps, never ticket content or configured credentials. Unconfirmed counts include active in-flight writes and do not authorize a retry.
- Enabled intake/webhook processing requires a scoped JQL, HTTPS and credentials; anonymous loopback HTTP remains available for isolated fixtures. Webhooks additionally require a secret of at least 32 characters. Enabled automation requires a named owner, an intake/webhook trigger and all three workflow statuses. Runtime owner permission failures remain visible as readiness codes.
- Existing HTTP paths and JSON field names remain stable. Internal Java training/proposal value records now live in domain. This is a modular monolith refactor; live acceptance remains pending the previously documented access constraints.

## Demo evidence usability — 2026-12-13

Branch: `master-improvement`. Scope: explain recurring proposals using currently accessible Jira sources and select exact training witnesses from source passages. No database migration or live Jira mutation was needed for implementation verification.

- Recurring proposals expose source titles and scope, common words, minimum pairwise Jaccard similarity, configured threshold/window/minimum count, and incomplete or changed evidence. The response is a current read, not a historical snapshot, and does not establish a shared root cause.
- Knowledge reviewers can load source title/description/comments, select an exact 20–2000 character passage, and fill the witness without losing Persian spacing. Generated Radpa comments are excluded. Changing the source key invalidates the displayed source and selected quote; final submission still rechecks evidence.
- New read endpoints require an authenticated connected account and explicit permissions. Proposal evidence is limited to the current user's proposal and current accessible Jira results. Training source lookup requires `KNOWLEDGE_REVIEW` plus `JIRA_READ`.
- Validation: 212 Java tests and 52 JavaScript tests passed. Browser checks with synthetic API responses verified explanation rendering, exact Persian selection, product autofill, source reset, mobile document overflow and absence of browser exceptions. Live Jira acceptance remains pending; no deployment or merge is implied by branch publication.
- API reference and demo walkthrough updated in `API.md` and `DEMO.md`.

## Software clarification — 2026-12-14 (implemented locally)

Branch: `master-improvement`. User requested the missing-information comment workflow on Jira Software. Notion coordination remains waived by the user's earlier instruction. No live Jira write or deployment is part of this verification.

Implementation: Software platform comments (ADF v3 / text v2), reporter replies in review and intake, platform public-comment reconciliation, role-restricted timeout notes, OAuth role configuration propagation, and Software message settings/receipts in the existing UI. JSM transport and closed-ticket closure publication remain separate. Review and intake now use consistent product metadata so content fingerprints do not reject valid clarification drafts or lose their deadline receipt.

Validation: all 221 Java tests and 53 JavaScript tests passed. Software-only HTTP fixtures cover v2 text/v3 ADF, public vs role-restricted visibility, exact public-comment reconciliation after an ambiguous POST, transition-only retry, and rejection for closed/human-owned/unsupported projects. The real workflow with SQLite and the HTTP adapter covers acknowledgement-before-clarification, replay without duplicate comments, partial-reply deadline reset, completion, human stop, and restricted timeout handover. Same-account reporter/bot messages are distinguished using a comment property and body hash. Existing JSM and API permission regression tests passed. Verification used isolated fixtures; no live Jira write or deployment was performed. Changes are prepared on master-improvement for branch publication at the user’s request.

## Similar-ticket retrieval and AI review — 2026-12-15 (local)

User requested explaining the existing JQL → AI algorithm, then improving it. Branch: `master-improvement`; baseline `59e8e96`. Notion coordination remains waived. Scope is `JiraTicketReview` similarity; local approved-knowledge missing-information rules and recurring-ticket grouping are independent.

Implemented: weighted Persian-normalized terms from title/description/recent non-Radpa replies; two-pass multi-term and broad-comment retrieval; bounded v2/v3 pagination; POST search to avoid URL limits; relevance ranking with broad-only shortlist capacity; metadata-aware AI comparison with explicit contradiction/abstention rules; mandatory validated quotes from both current and candidate; versioned prompt resource and revision inputs. Existing closed-status/visibility/read permissions and publication guards remain. Oversized evidence fails explicitly rather than silently claiming no match.

Validation: full Java regression passed, 234 tests with zero failures/errors/skips (log /tmp/radpa-similarity-full-tests.log). git diff --check passed. Tests use synthetic Jira HTTP fixtures and stubbed model responses; no live Jira/model acceptance or measured precision/recall claim. The user requested a local commit on master-improvement after verification. No push, merge or deployment is included. Remaining: analyst-labelled live acceptance when a suitable environment is available.

## Explicit similarity decisions — 2026-12-16 (implemented locally)

User reported that model explanations reject candidates but they still appear as similar Jira tickets. Clean baseline: `2559444` on `master-improvement`. Notion remains waived. Scope: structured model assessments with explicit decisions, fail-closed filtering before UI/publication/linking, regression tests. The user subsequently requested committing and publishing this change on master-improvement. No live Jira write or deployment is included.

Implemented model `assessments` with required SIMILAR/NOT_SIMILAR/INSUFFICIENT_EVIDENCE decisions; only explicit, witnessed SIMILAR entries enter public `similar`. Missing/uncertain/rejected decisions and contradictory duplicate decisions are excluded. Application layer repeats the decision gate before response/publication/linking. Active prompt and revision bumped to v3. Public UI/API shape and JQL retrieval remain unchanged.

Verification: all 240 Java tests and 53 JavaScript tests passed; git diff --check passed. Regression cases cover mixed/all rejected decisions, missing/unknown decisions, legacy response rejection, conflicting duplicates in both orders, and exclusion from publication/link creation even with valid quotes. Logs: /tmp/radpa-decisions-full.log and /tmp/radpa-decisions-js.log. No live Jira/model acceptance or deployment performed. Changes are prepared for commit and branch publication at the user’s request. Existing Jira comments/links are not removed; rerun analysis after deploying/restarting the new server and refreshing the page.

## Optional similarity excerpts — 2026-12-16 (verified; prepared for branch publication)

User requested relaxing the exact two-sided quotation gate after confirmed matches disappeared, followed by commit and push. Baseline `bf2cc3c`, branch `master-improvement`. Keep explicit SIMILAR decision/reason and rejection filtering, but make excerpts optional; invalid excerpts are omitted rather than hiding a confirmed match. Recorded resolutions remain verbatim-only. No live Jira write or deployment included; Notion remains waived.

Implemented optional excerpts in prompt v4 and both validation layers. Explicit SIMILAR plus a nonblank technical reason and a known/read candidate permits display; missing/short/paraphrased excerpts no longer discard the match. Unverified excerpts/fixes are omitted, and publication has no empty witness label. Rejected/uncertain/missing/conflicting decisions remain excluded. Revision bumped to similarity-v4.

Verification: all 242 Java tests and 53 JavaScript tests passed; git diff --check passed. Logs: /tmp/radpa-optional-quotes-full.log and /tmp/radpa-optional-quotes-js.log. Regression coverage includes null/empty/short/paraphrased/oversized excerpts, invalid fix omission and publishing a confirmed match without a witness label. User authorized commit and push to master-improvement. No live Jira/model acceptance or deployment performed. Rerun analysis after the server is updated; existing comments/links remain unchanged.
