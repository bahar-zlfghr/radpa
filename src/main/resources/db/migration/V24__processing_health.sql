CREATE TABLE processing_checkpoints (
  processor VARCHAR(40) PRIMARY KEY,
  last_success_at BIGINT,
  last_failure_at BIGINT
);
INSERT INTO radpa_role_permissions(role_id,permission_key) VALUES ('SYSTEM_ADMIN','PROCESSING_READ');
INSERT INTO radpa_role_permissions(role_id,permission_key) VALUES ('OPERATOR','PROCESSING_READ');
