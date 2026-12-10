CREATE TABLE jira_email_preferences (
  username VARCHAR(255) PRIMARY KEY,
  enabled BOOLEAN NOT NULL,
  configured_at BIGINT NOT NULL,
  preferences TEXT NOT NULL
);

CREATE TABLE jira_email_outbox (
  username VARCHAR(255) NOT NULL,
  issue_id VARCHAR(80) NOT NULL,
  configured_at BIGINT NOT NULL,
  recipient VARCHAR(254) NOT NULL,
  subject TEXT NOT NULL,
  body TEXT NOT NULL,
  delivery_status VARCHAR(16) NOT NULL,
  PRIMARY KEY (username, issue_id)
);

CREATE INDEX jira_email_outbox_pending ON jira_email_outbox (delivery_status);
