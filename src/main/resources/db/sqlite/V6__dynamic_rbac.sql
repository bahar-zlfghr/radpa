ALTER TABLE radpa_users ADD COLUMN display_name VARCHAR(160);
CREATE TABLE radpa_roles (
  id VARCHAR(80) PRIMARY KEY,
  name VARCHAR(160) NOT NULL
);
CREATE TABLE radpa_role_permissions (
  role_id VARCHAR(80) NOT NULL REFERENCES radpa_roles(id),
  permission_key VARCHAR(80) NOT NULL,
  PRIMARY KEY (role_id, permission_key)
);
CREATE TABLE radpa_user_roles (
  username VARCHAR(160) NOT NULL REFERENCES radpa_users(username),
  role_id VARCHAR(80) NOT NULL REFERENCES radpa_roles(id),
  PRIMARY KEY (username, role_id)
);
CREATE INDEX idx_radpa_user_roles_role ON radpa_user_roles(role_id);
CREATE TABLE radpa_access_audit (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  actor VARCHAR(160) NOT NULL,
  action VARCHAR(80) NOT NULL,
  target VARCHAR(160) NOT NULL,
  at_ms BIGINT NOT NULL
);

INSERT INTO radpa_roles(id,name) VALUES
  ('SYSTEM_ADMIN','مدیر سیستم'), ('OPERATOR','اپراتور'),
  ('KNOWLEDGE_REVIEWER','بازبین دانش'), ('JIRA_PUBLISHER','ناشر Jira');
INSERT INTO radpa_role_permissions(role_id,permission_key) VALUES
  ('SYSTEM_ADMIN','USERS_MANAGE'), ('SYSTEM_ADMIN','ROLES_MANAGE'),
  ('SYSTEM_ADMIN','TICKETS_READ'), ('SYSTEM_ADMIN','TICKETS_WRITE'),
  ('SYSTEM_ADMIN','KNOWLEDGE_REVIEW'), ('SYSTEM_ADMIN','EVALUATIONS_MANAGE'),
  ('SYSTEM_ADMIN','JIRA_READ'), ('SYSTEM_ADMIN','JIRA_PUBLISH'),
  ('SYSTEM_ADMIN','SETTINGS_MANAGE'),
  ('OPERATOR','TICKETS_READ'), ('OPERATOR','TICKETS_WRITE'),
  ('KNOWLEDGE_REVIEWER','TICKETS_READ'), ('KNOWLEDGE_REVIEWER','TICKETS_WRITE'),
  ('KNOWLEDGE_REVIEWER','KNOWLEDGE_REVIEW'), ('KNOWLEDGE_REVIEWER','EVALUATIONS_MANAGE'),
  ('JIRA_PUBLISHER','TICKETS_READ'), ('JIRA_PUBLISHER','TICKETS_WRITE'),
  ('JIRA_PUBLISHER','JIRA_READ'), ('JIRA_PUBLISHER','JIRA_PUBLISH');
INSERT INTO radpa_user_roles(username,role_id)
  SELECT username,role FROM radpa_users;
