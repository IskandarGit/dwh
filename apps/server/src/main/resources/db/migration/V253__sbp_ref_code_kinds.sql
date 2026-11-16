set lock_timeout = '2s';
set statement_timeout = '60s';

-- Module sbp: other kinds of code of a reference book. A book keeps one row per thing under one code of its own,
-- while the same things often go by another coding too (the registry of one office and of another). Such a coding
-- is a column of the book marked code_kind: its cell holds the code — or the codes, through a semicolon — the row
-- goes by in that coding, and a code of a kind belongs to one row of the book. A column of a data file points at the
-- book and names the kind its values are written in, so two books that list the same things under different codes
-- become one book with two kinds of code.
alter table sbp_ref_cols
  add column code_kind boolean not null default false,
  add constraint sbp_ref_cols_ck_code_kind check (not code_kind or col_type = 'text');
