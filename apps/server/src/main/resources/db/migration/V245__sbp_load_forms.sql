set lock_timeout = '2s';
set statement_timeout = '60s';
-- destructive: approved
-- reason: the update fills form_no, a column this same migration adds, with the id of every load already
--         loaded: each begins a form of its own. No value a person entered is changed.
-- approved_by: Iskandar Bahodirov (owner of module sbp), 2026-11-16

-- Module sbp: loads of one form, what the whole file belongs to, the memory of columns and the counts of rows.
--
-- A form is a chain of loads of files of one layout: a file for a new period, or a corrected file that takes the
-- place of an older one. form_no is the number of the load the chain began with; it is a number and not a link,
-- for the first load of a chain may be removed while the chain lives on.
alter table sbp_loads
  add column form_no bigint,
  add column origin_id bigint,       -- the load this file is brought for: to take its place or as its new period
  add column origin_kind text,       -- 'replace' — the old load is removed once this one is loaded; 'period' — it stays
  add column period_chosen boolean not null default false,  -- a person chose the source of the period, not the program
  add column above jsonb,            -- the texts of the cells above the header, as they were when the rows were loaded
  add constraint sbp_loads_fk_origin foreign key (origin_id) references sbp_loads (id) on delete set null,
  add constraint sbp_loads_ck_origin check (origin_kind is null or origin_kind in ('replace', 'period')),
  add constraint sbp_loads_ck_above check (above is null or jsonb_typeof(above) = 'array');

-- Loads that are already loaded begin a form each. This fills a new column and is not a change a person made:
-- the audit trigger asks for an actor a migration has none of, so it is put aside for this one statement.
alter table sbp_loads disable trigger sbp_loads_audit_trg;
update sbp_loads set form_no = id where status = 'loaded';
alter table sbp_loads enable trigger sbp_loads_audit_trg;

alter table sbp_loads
  add constraint sbp_loads_ck_form check (status <> 'loaded' or form_no is not null);

create index sbp_loads_origin_id_idx on sbp_loads (origin_id) where origin_id is not null;

-- "The whole file belongs to": a load has no column for a reference book, yet all its rows are of one row of that
-- book — the branch named in the name of the file, on the sheet, in the header or above it. The program sets the
-- key when exactly one row of the book fits (auto says where it was found); a person may set another or take it
-- away, and a key taken away by hand is not set by the program again (declined).
create table sbp_load_keys (
  load_id bigint not null,
  ref_id bigint not null,
  code text,                         -- the code of the row of the book; null — declined
  declined boolean not null default false,
  auto jsonb,                        -- where the program found the key; null — a person set it
  constraint sbp_load_keys_pkey primary key (load_id, ref_id),
  constraint sbp_load_keys_fk_load foreign key (load_id) references sbp_loads (id) on delete cascade,
  constraint sbp_load_keys_fk_ref foreign key (ref_id) references sbp_refs (id),
  constraint sbp_load_keys_ck_state check ((code is not null) <> declined),
  constraint sbp_load_keys_ck_auto check (auto is null or (code is not null and jsonb_typeof(auto) = 'array'))
);

create index sbp_load_keys_ref_id_idx on sbp_load_keys (ref_id);

-- The memory of columns: what a person left in every column when the rows were loaded, by the signature of the
-- header — the letters and the names of the named columns. A file with the same header gets the same columns.
create table sbp_column_memos (
  signature_sha256 text not null,
  columns jsonb not null,
  modified_at timestamptz not null default now(), modified_by text not null,
  constraint sbp_column_memos_pkey primary key (signature_sha256),
  constraint sbp_column_memos_ck_signature check (signature_sha256 ~ '^[0-9a-f]{64}$'),
  constraint sbp_column_memos_ck_columns check (jsonb_typeof(columns) = 'array')
);

-- The counts of the rows of a loaded load, as the list of loads shows them. They are worked out from the rows and
-- the reference books; stamp tells the state of both they were worked out for, and another stamp means they are
-- worked out anew.
create table sbp_load_counts (
  load_id bigint not null,
  stamp text not null,
  read_rows integer not null,
  loaded_rows integer not null,
  rejected_rows integer not null,
  total_state text not null,         -- 'none' — the file has no total; 'empty' — no numbers in it; 'ok'; 'bad'
  total_cols integer not null default 0,
  total_bad integer not null default 0,
  constraint sbp_load_counts_pkey primary key (load_id),
  constraint sbp_load_counts_fk_load foreign key (load_id) references sbp_loads (id) on delete cascade,
  constraint sbp_load_counts_ck_rows check (read_rows >= 0 and loaded_rows >= 0 and rejected_rows >= 0),
  constraint sbp_load_counts_ck_total check (total_state in ('none', 'empty', 'ok', 'bad'))
);
