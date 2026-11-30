set lock_timeout = '2s';
set statement_timeout = '60s';
-- destructive: approved
-- reason: drops only a check of table sbp_ref_cols of this same module (V239): a link column of a reference book
--         may now point at its own book — a branch names its head office, a row of the same book. No row and no
--         value is lost, and every column that passed the check passes without it.
-- approved_by: Iskandar Bahodirov (owner of module sbp), 2026-11-27

alter table sbp_ref_cols drop constraint sbp_ref_cols_ck_not_self;
