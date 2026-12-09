CREATE TABLE radpa_users (
  username VARCHAR(160) PRIMARY KEY,
  password_hash VARCHAR(100) NOT NULL,
  role VARCHAR(40) NOT NULL,
  created_by VARCHAR(160) NOT NULL,
  created_at BIGINT NOT NULL,
  updated_by VARCHAR(160) NOT NULL,
  updated_at BIGINT NOT NULL,
  CONSTRAINT chk_radpa_user_role CHECK (role IN (
    'SYSTEM_ADMIN', 'OPERATOR', 'KNOWLEDGE_REVIEWER', 'JIRA_PUBLISHER'))
);
