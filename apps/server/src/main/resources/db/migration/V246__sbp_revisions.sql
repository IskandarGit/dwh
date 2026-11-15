set lock_timeout = '2s';
set statement_timeout = '60s';

-- Module sbp: the revision of a data load and of a row of a reference book. A change names the revision it was
-- made from (If-Match), so the second of two concurrent saves is refused instead of overwriting the first. A book
-- has its revision since V239.
alter table sbp_loads add column lock_version integer not null default 0;
alter table sbp_ref_rows add column lock_version integer not null default 0;
