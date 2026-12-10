set lock_timeout = '2s';
set statement_timeout = '60s';

-- Module sbp: composite columns of a reference book. A person builds such a column of other columns of the same
-- book — picks them and their order ("place name" + "suffix") — and the program keeps the ready text in the row,
-- in vals under the id of the column, like any other value; every other place only reads it. The database cannot
-- work the text out itself: a part may be a link, and the name behind a link lives in a row of another book, so the
-- program fills it when a row is saved, when a sheet is loaded and when a name the row reads is changed.
-- Like a kind of code (V253), a composite column is stored as a text column with a mark: parts holds its parts in
-- order — "code", "name" or the id of a column of the book as a text.
alter table sbp_ref_cols
  add column parts jsonb,
  add constraint sbp_ref_cols_ck_parts
    check (parts is null or (col_type = 'text' and not code_kind and jsonb_typeof(parts) = 'array'));
