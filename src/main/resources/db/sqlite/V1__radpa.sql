create table radpa_settings (
  id integer primary key,
  wait_minutes integer not null,
  time_offset bigint not null
);

create table tickets (
  id varchar(36) primary key,
  version bigint not null,
  ticket_key varchar(64) not null unique,
  title varchar(180) not null,
  description varchar(10000) not null,
  module varchar(100) not null,
  urgent boolean not null,
  phase varchar(24) not null,
  queue varchar(24) not null,
  human_started boolean not null,
  followup_closed boolean not null,
  fields clob,
  comments clob,
  events clob,
  evidence clob,
  suggestions clob,
  missing clob,
  requested clob,
  waiting_since bigint,
  deadline bigint,
  created_at bigint not null,
  route_suggestion varchar(1000)
);
create index idx_tickets_waiting on tickets(phase, deadline);

create table knowledge (
  id varchar(36) primary key,
  version bigint not null default 0,
  origin_id varchar(36),
  reviewer varchar(200),
  reviewed_at bigint,
  applicability varchar(2000),
  match_terms clob,
  field_evidence clob,
  title varchar(1000) not null,
  problem varchar(10000),
  module varchar(100),
  cause varchar(6000),
  solution varchar(10000),
  route varchar(100),
  verified boolean not null,
  synthetic boolean not null default false,
  source varchar(1000),
  source_quote varchar(10000),
  source_key varchar(255) unique,
  requirements clob,
  created_at bigint not null
);

create table import_guard (id integer primary key);
insert into import_guard (id) values (1);

create table evaluations (
  id varchar(36) primary key,
  label varchar(200) not null,
  created_at bigint not null,
  knowledge_fingerprint varchar(64) not null,
  report clob not null
);
