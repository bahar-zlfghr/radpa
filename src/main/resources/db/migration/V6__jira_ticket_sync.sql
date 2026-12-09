ALTER TABLE tickets ADD COLUMN jira_updated_at BIGINT;
ALTER TABLE tickets ADD COLUMN jira_status_category VARCHAR(24);
ALTER TABLE tickets ADD COLUMN jira_status_name VARCHAR(100);
