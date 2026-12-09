create table radpa_settings (id integer primary key,wait_minutes integer not null,time_offset bigint not null);
create table tickets (
 id varchar(36) primary key,version bigint not null,ticket_key varchar(64) not null unique,title varchar(180) not null,description varchar(10000) not null,module varchar(100) not null,urgent boolean not null,phase varchar(24) not null,queue varchar(24) not null,human_started boolean not null,followup_closed boolean not null,
 fields json,comments json,events json,evidence json,suggestions json,missing json,requested json,waiting_since bigint,deadline bigint,created_at bigint not null,route_suggestion varchar(1000)
);
create index idx_tickets_waiting on tickets(phase,deadline);
create table knowledge (
 id varchar(36) primary key,title varchar(1000) not null,problem varchar(10000),module varchar(100),cause varchar(6000),solution varchar(10000),route varchar(100),verified boolean not null,source varchar(1000),source_quote varchar(10000),source_key varchar(255) unique,requirements json,created_at bigint not null
);
