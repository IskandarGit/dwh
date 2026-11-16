set lock_timeout = '2s';
set statement_timeout = '60s';
-- destructive: approved
-- reason: sbp_loads is a table of this same module (V242), not released yet. file_id may now be empty, for the
--         file is let go once its rows are loaded; the check of status is dropped only to be added again in
--         the same statement with the new status 'loaded'. No row and no value is lost.
-- approved_by: Iskandar Bahodirov (owner of module sbp), 2026-11-16

-- Module sbp: the rows of a load. When a person presses "load", the rows under the header are kept here by the
-- columns that are loaded, as the file gave them: the rows of totals and the rows of the other cuts too, marked,
-- so the counts of the load can be told again at any time. Whether a row is refused is not kept: it is worked out
-- anew against the reference books, so a code added to a book later lets its rows in. The file itself is let go
-- once the rows are here.
create table sbp_load_rows (
  load_id bigint not null,
  row_no integer not null,         -- the number of the row, as Excel numbers it
  total boolean not null default false,
  why jsonb,                       -- why the row is a row of totals
  cut integer not null default 0,  -- the cut the row lies in, from 1; 0 — the sheet has no cuts
  cells jsonb not null,            -- the cells by the loaded columns, in their order; null — an empty cell
  constraint sbp_load_rows_pkey primary key (load_id, row_no),
  constraint sbp_load_rows_fk_load foreign key (load_id) references sbp_loads (id) on delete cascade,
  constraint sbp_load_rows_ck_row_no check (row_no >= 1),
  constraint sbp_load_rows_ck_cut check (cut >= 0),
  constraint sbp_load_rows_ck_cells check (jsonb_typeof(cells) = 'array')
);

alter table sbp_loads
  alter column file_id drop not null,
  add column period_source text,   -- where the period comes from: 'header', 'load' or the letters of a date column
  add column cuts jsonb,           -- the cuts of the sheet as they were when the rows were loaded
  add column loaded_at timestamptz,
  drop constraint sbp_loads_ck_status,
  add constraint sbp_loads_ck_status check (status in ('draft', 'loaded')),
  add constraint sbp_loads_ck_loaded check ((status = 'loaded') = (loaded_at is not null)),
  add constraint sbp_loads_ck_file check (status = 'loaded' or file_id is not null),
  add constraint sbp_loads_ck_period check (period_source is null or period_source ~ '^(header|load|[A-Z]{1,3})$');
