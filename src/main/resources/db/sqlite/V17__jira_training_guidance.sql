CREATE TABLE jira_training_rules (
  id VARCHAR(36) PRIMARY KEY,
  product VARCHAR(255) NOT NULL,
  terms TEXT NOT NULL,
  source_key VARCHAR(80) NOT NULL,
  source_quote TEXT NOT NULL,
  guidance TEXT NOT NULL,
  approved_by VARCHAR(255) NOT NULL,
  approved_at BIGINT NOT NULL,
  active BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE TABLE jira_training_suggestions (
  id VARCHAR(64) PRIMARY KEY,
  username VARCHAR(255) NOT NULL,
  issue_id VARCHAR(80) NOT NULL,
  issue_key VARCHAR(80) NOT NULL,
  rule_id VARCHAR(36) NOT NULL,
  content_hash VARCHAR(64) NOT NULL,
  body TEXT NOT NULL,
  body_hash VARCHAR(64) NOT NULL,
  state VARCHAR(20) NOT NULL,
  internal_recorded BOOLEAN NOT NULL DEFAULT FALSE,
  updated_at BIGINT NOT NULL,
  public_comment_id VARCHAR(80)
);
