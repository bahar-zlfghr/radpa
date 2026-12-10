CREATE TABLE jira_dashboard_preferences (
  username VARCHAR(255) PRIMARY KEY,
  filters TEXT NOT NULL
);
ALTER TABLE jira_email_outbox ADD COLUMN attempted_at BIGINT;
ALTER TABLE jira_email_outbox ADD COLUMN reconciled_at BIGINT;
ALTER TABLE jira_email_outbox ADD COLUMN reconciled_by VARCHAR(255);
