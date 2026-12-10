CREATE TABLE jira_event_inbox (
  event_hash VARCHAR(64) PRIMARY KEY,
  issue_key VARCHAR(80) NOT NULL,
  state VARCHAR(20) NOT NULL,
  attempts INTEGER NOT NULL DEFAULT 0,
  available_at BIGINT NOT NULL,
  lease_token VARCHAR(36),
  received_at BIGINT NOT NULL
);
CREATE INDEX idx_jira_inbox_due ON jira_event_inbox(state, available_at);
CREATE TABLE jira_handover_outbox (
  issue_id VARCHAR(80) PRIMARY KEY,
  state VARCHAR(20) NOT NULL,
  available_at BIGINT NOT NULL,
  lease_token VARCHAR(36)
);
