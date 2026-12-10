ALTER TABLE tickets ADD COLUMN handled_by VARCHAR(255);
CREATE TABLE jira_issue_lifecycle (
  issue_id VARCHAR(80) PRIMARY KEY,
  issue_key VARCHAR(80) NOT NULL,
  is_closed BOOLEAN NOT NULL,
  cycle INTEGER NOT NULL
);
CREATE TABLE jira_closure_templates (
  version BIGINT PRIMARY KEY,
  items TEXT NOT NULL,
  created_by VARCHAR(255) NOT NULL
);
CREATE TABLE jira_closure_reviews (
  id VARCHAR(36) PRIMARY KEY,
  issue_id VARCHAR(80) NOT NULL,
  issue_key VARCHAR(80) NOT NULL,
  cycle INTEGER NOT NULL,
  owner VARCHAR(255),
  version BIGINT NOT NULL DEFAULT 0,
  template_version BIGINT NOT NULL,
  items TEXT NOT NULL,
  answers TEXT NOT NULL,
  state VARCHAR(20) NOT NULL,
  submitted_by VARCHAR(255),
  updated_at BIGINT NOT NULL,
  UNIQUE(issue_id,cycle)
);
