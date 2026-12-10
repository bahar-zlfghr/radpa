CREATE TABLE jira_training_delivery (
  issue_id VARCHAR(80) NOT NULL,
  rule_id VARCHAR(36) NOT NULL,
  state VARCHAR(20) NOT NULL,
  body_hash VARCHAR(64) NOT NULL,
  updated_at BIGINT NOT NULL,
  public_comment_id VARCHAR(80),
  PRIMARY KEY (issue_id, rule_id)
);
INSERT INTO jira_training_delivery(issue_id,rule_id,state,body_hash,updated_at,public_comment_id)
SELECT issue_id,rule_id,state,body_hash,updated_at,public_comment_id
FROM jira_training_suggestions WHERE state IN ('POSTING','SENT','REJECTED');
