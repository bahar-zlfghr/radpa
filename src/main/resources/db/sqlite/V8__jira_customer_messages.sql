CREATE TABLE jira_customer_message_preferences (
  username VARCHAR(255) PRIMARY KEY,
  acknowledgement_mode VARCHAR(20) NOT NULL,
  acknowledgement_template TEXT NOT NULL,
  clarification_mode VARCHAR(20) NOT NULL,
  clarification_template TEXT NOT NULL
);

CREATE TABLE jira_customer_message_delivery (
  issue_id VARCHAR(80) NOT NULL,
  kind VARCHAR(24) NOT NULL,
  reply_id VARCHAR(80) NOT NULL,
  status VARCHAR(24) NOT NULL,
  target_status VARCHAR(255) NOT NULL,
  updated_at BIGINT NOT NULL,
  active_issue_id VARCHAR(80) UNIQUE,
  PRIMARY KEY (issue_id, kind, reply_id)
);
