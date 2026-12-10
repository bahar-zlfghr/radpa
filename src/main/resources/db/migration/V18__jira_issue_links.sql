CREATE TABLE jira_link_delivery (
  source_id VARCHAR(80) NOT NULL,
  target_key VARCHAR(80) NOT NULL,
  state VARCHAR(20) NOT NULL,
  requested_by VARCHAR(255) NOT NULL,
  updated_at BIGINT NOT NULL,
  PRIMARY KEY(source_id,target_key)
);
