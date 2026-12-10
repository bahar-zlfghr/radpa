CREATE TABLE jira_assistance_policies (
  username VARCHAR(255) PRIMARY KEY,
  policy TEXT NOT NULL
);
CREATE TABLE jira_recurring_proposals (
  id VARCHAR(64) NOT NULL,
  username VARCHAR(255) NOT NULL,
  scope_hash VARCHAR(64) NOT NULL,
  product VARCHAR(255) NOT NULL,
  sources TEXT NOT NULL,
  state VARCHAR(20) NOT NULL,
  jira_key VARCHAR(80),
  internal_recorded BOOLEAN NOT NULL DEFAULT FALSE,
  links_recorded BOOLEAN NOT NULL DEFAULT FALSE,
  updated_at BIGINT NOT NULL,
  PRIMARY KEY(id,username)
);
CREATE TABLE jira_improvement_delivery (
  id VARCHAR(64) PRIMARY KEY,
  state VARCHAR(20) NOT NULL,
  project_key VARCHAR(80) NOT NULL,
  jira_key VARCHAR(80),
  created_by VARCHAR(255) NOT NULL
);
