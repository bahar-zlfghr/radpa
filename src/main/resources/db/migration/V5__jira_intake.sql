ALTER TABLE tickets ADD COLUMN jira_issue_id VARCHAR(32);
ALTER TABLE tickets ADD CONSTRAINT uq_tickets_jira_issue UNIQUE (jira_issue_id);
ALTER TABLE tickets ADD COLUMN jira_reviewed_version VARCHAR(80);
ALTER TABLE tickets ADD COLUMN jira_comment_attempted BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE tickets ADD COLUMN jira_comment_id VARCHAR(32);
