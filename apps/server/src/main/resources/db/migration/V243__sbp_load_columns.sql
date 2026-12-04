set lock_timeout = '2s';
set statement_timeout = '60s';

-- Module sbp: what every column of the chosen sheet of a load holds, as a person left it — a link to a reference
-- book, a number, a date, a text, a value the file works out itself, or "not loaded" — and which cut of the sheet
-- is loaded. Empty while nobody changed the guess of the program: the guess is then made anew on every reading.
-- A new sheet or a new place of the header clears both.
alter table sbp_loads
  add column columns jsonb,
  add column cut integer,
  add constraint sbp_loads_ck_cut check (cut is null or cut >= 1);
