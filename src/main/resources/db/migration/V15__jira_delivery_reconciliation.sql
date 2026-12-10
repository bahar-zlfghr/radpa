ALTER TABLE jira_customer_message_delivery ADD COLUMN body_hash VARCHAR(64);
ALTER TABLE jira_customer_message_delivery ADD COLUMN reconciled_by VARCHAR(255);
ALTER TABLE jira_customer_message_delivery ADD COLUMN reconciled_comment_id VARCHAR(80);
