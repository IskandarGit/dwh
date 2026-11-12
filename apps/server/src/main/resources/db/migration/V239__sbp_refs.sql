set lock_timeout = '2s';
set statement_timeout = '60s';

-- Module sbp: reference books a person defines on the screen (name, own columns, rows). A book and a column are never
-- deleted: a book goes to the archive, a column is hidden, and the values of a hidden column stay in the rows.
create table sbp_refs (
  id bigint generated always as identity primary key,
  name text not null,
  descr text not null default '',
  code_len integer not null,
  code_pad boolean not null default false,
  name_len integer not null,
  lock_version integer not null default 0,
  archived_at timestamptz, archived_by text,
  created_at timestamptz not null default now(), created_by text not null,
  modified_at timestamptz not null default now(), modified_by text not null,
  constraint sbp_refs_ck_name check (length(btrim(name)) between 1 and 200),
  constraint sbp_refs_ck_code_len check (code_len between 1 and 50),
  constraint sbp_refs_ck_name_len check (name_len between 1 and 1000)
);
-- One live book per name; an archived book frees its name.
create unique index sbp_refs_name_uq on sbp_refs (name) where archived_at is null;

create table sbp_ref_cols (
  id bigint generated always as identity primary key,
  ref_id bigint not null,
  ordinal integer not null,
  name text not null,
  col_type text not null,
  text_len integer,                -- only for text
  target_ref_id bigint,            -- only for ref: the book whose row codes the column holds
  choices jsonb,                   -- only for choice: an array of texts
  required boolean not null default false,
  hidden_at timestamptz, hidden_by text,
  constraint sbp_ref_cols_fk_ref foreign key (ref_id) references sbp_refs (id),
  constraint sbp_ref_cols_fk_target foreign key (target_ref_id) references sbp_refs (id),
  constraint sbp_ref_cols_ck_name check (length(btrim(name)) between 1 and 200),
  constraint sbp_ref_cols_ck_type check (col_type in ('text','number','date','bool','choice','ref')),
  constraint sbp_ref_cols_ck_text_len check (text_len is null or text_len between 1 and 1000),
  constraint sbp_ref_cols_ck_target check ((col_type = 'ref') = (target_ref_id is not null)),
  constraint sbp_ref_cols_ck_not_self check (target_ref_id is null or target_ref_id <> ref_id)
);
create unique index sbp_ref_cols_ref_id_name_uq on sbp_ref_cols (ref_id, lower(name)) where hidden_at is null;
create index sbp_ref_cols_ref_idx on sbp_ref_cols (ref_id, ordinal);
create index sbp_ref_cols_target_idx on sbp_ref_cols (target_ref_id) where target_ref_id is not null;

create table sbp_ref_rows (
  id bigint generated always as identity primary key,
  ref_id bigint not null,
  code text not null,
  name text not null default '',
  vals jsonb not null default '{}'::jsonb,   -- column id -> value (text, number or boolean)
  created_at timestamptz not null default now(), created_by text not null,
  modified_at timestamptz not null default now(), modified_by text not null,
  constraint sbp_ref_rows_fk_ref foreign key (ref_id) references sbp_refs (id),
  constraint sbp_ref_rows_ck_code check (length(code) between 1 and 50),
  constraint sbp_ref_rows_ck_vals check (jsonb_typeof(vals) = 'object')
);
create unique index sbp_ref_rows_ref_id_code_uq on sbp_ref_rows (ref_id, code);

select fnd_audit_enable('sbp_refs', 'id');
select fnd_audit_enable('sbp_ref_cols', 'id');
select fnd_audit_enable('sbp_ref_rows', 'id');
