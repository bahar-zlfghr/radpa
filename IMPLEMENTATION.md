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
