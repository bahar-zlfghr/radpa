ALTER TABLE jira_customer_message_delivery ADD COLUMN posted_at BIGINT;
ALTER TABLE jira_customer_message_delivery ADD COLUMN source_hash VARCHAR(64);
