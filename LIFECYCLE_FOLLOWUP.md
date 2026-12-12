# Lifecycle and workspace follow-up

Local branch master-improvement. Local commits only; no push, merge or deployment. Notion coordination remains waived by the user.

1. Replace training/recurring proposal and delivery state strings with typed states and explicit transition contracts. Derive atomic SQL source-state guards from those contracts while preserving existing JSON/SQL names and receipt ownership.
2. Extract ticket command/dialog orchestration and customer-message form behavior from app.mjs; keep routing and shared screen state in the shell. Verify concurrency, failure recovery and current-state behavior.
3. Recheck live acceptance readiness for the selected RADPA project. Execute isolated adapter/worker regressions where live application credentials or compatible JSM paths are unavailable. Clearly distinguish local verification from live acceptance.

Stage 1: 18 focused Java tests passed, including six new SQLite lifecycle regressions. Confirmed writes cannot regress to rejected, unknown writes cannot be reclaimed, only definite rejection enables retry, dismissed suggestions cannot be revived by old receipts, and proposals cannot be dismissed during creation. Training/proposal enum JSON names remain unchanged; invalid receipt names fail closed. No database migration is needed. The paired recurring receipt/proposal updates remain transactional.

Live preflight: the Atlassian connector lists the selected site and confirms project RADPA is Jira Software. Application-side Jira credential environment variables are absent in this execution environment. Connector access is not evidence that the application adapter is authenticated. No live write has been performed.

Stage 2: 49 frontend checks passed, including seven new command/form regressions. Ticket commands and dialogs now live in ticket-workspace.mjs; Jira customer-message settings/publication/reconciliation forms live in jira-message-forms.mjs. Duplicate commands return an explicit in-progress result, avoiding a premature success notification or tab change. Form handlers read current selection and receipt tokens at use time, restore disabled buttons on failure, and send only a comment reference for reconciliation. The app delegates only matching form types before awaiting, preserving synchronous prevention of native submission.
