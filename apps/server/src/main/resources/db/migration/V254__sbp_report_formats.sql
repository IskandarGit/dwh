set lock_timeout = '2s';
set statement_timeout = '60s';

-- Module sbp: how the reports of the organization look. A format is a document: the settings of the whole table
-- (the font, the sizes, the lines, the decimals) and what the parts of a report are painted with — the title, the
-- head, the total, the subtotals, a kind of values, a value, a group of columns, a row. It names parts, never
-- cells, so one format fits every report. The formats that come with the program are not here: they are a file of
-- the program. Here are the formats the organization saved under names of its own.
create table sbp_report_formats (
  id bigint generated always as identity primary key,
  name text not null,
  -- The name in lower case, written by the server: the base lowers Latin letters only.
  name_key text not null,
  format jsonb not null,
  lock_version integer not null default 0,
  created_at timestamptz not null default now(),
  modified_at timestamptz not null default now(),
  constraint sbp_report_formats_ck_name check (length(btrim(name)) between 1 and 40),
  constraint sbp_report_formats_ck_format check (jsonb_typeof(format) = 'object')
);
-- One format per name: saving under the same name writes over it.
create unique index sbp_report_formats_name_key_uq on sbp_report_formats (name_key);

-- The format in force: one for all the reports of the organization — a format of the program by its id, or a saved
-- one. The table holds one row at most; no row — the standard format of the program is in force.
create table sbp_report_format_active (
  id smallint primary key default 1,
  preset text,
  format_id bigint,
  lock_version integer not null default 0,
  modified_at timestamptz not null default now(),
  constraint sbp_report_format_active_ck_single check (id = 1),
  constraint sbp_report_format_active_ck_one_of check ((preset is null) <> (format_id is null)),
  constraint sbp_report_format_active_fk_format foreign key (format_id) references sbp_report_formats (id)
);
create index sbp_report_format_active_format_id_idx on sbp_report_format_active (format_id);

-- What one saved report changes over the format of the organization; null — nothing. The code in use before this
-- migration neither reads nor writes the column.
alter table sbp_reports add column format jsonb;
alter table sbp_reports add constraint sbp_reports_ck_format
  check (format is null or jsonb_typeof(format) = 'object');

select fnd_audit_enable('sbp_report_formats', 'id');
select fnd_audit_enable('sbp_report_format_active', 'id');
