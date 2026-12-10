alter table tickets add column jira_reply_ids clob;

update tickets
set jira_reply_ids = (
      select json_group_array(substr(json_extract(value, '$.id'), 6))
      from json_each(coalesce(tickets.comments, '[]'))
      where json_extract(value, '$.id') like 'jira:%'
    ),
    comments = (
      select json_group_array(json(value))
      from json_each(coalesce(tickets.comments, '[]'))
      where json_extract(value, '$.id') not like 'jira:%'
        and json_extract(value, '$.kind') <> 'user'
    ),
    title = ticket_key,
    description = ''
where jira_issue_id is not null;

update knowledge
set title = 'نتیجه رسیدگی ' || (
      select t.ticket_key from tickets t where knowledge.source = t.ticket_key || ' · نتیجه ثبت‌شده کارشناس'
    ),
    problem = cause
where exists (
  select 1 from tickets t
  where t.jira_issue_id is not null and knowledge.source = t.ticket_key || ' · نتیجه ثبت‌شده کارشناس'
);
