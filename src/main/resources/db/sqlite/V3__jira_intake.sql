alter table tickets add column jira_issue_id varchar(32);
create unique index uq_tickets_jira_issue on tickets(jira_issue_id);
