set lock_timeout = '2s';
set statement_timeout = '60s';

-- Roles of a reference book: one book may stand in a data file several times ("bank of the payer", "bank of the
-- receiver"). The first role is the main one: it has no row here, only a name on the book (may be empty). The other
-- roles a person adds; "roles_on" switches the notion of a role on for the book.
alter table sbp_refs add column main_role text not null default '';
alter table sbp_refs add column roles_on boolean not null default false;
alter table sbp_refs add constraint sbp_refs_ck_main_role check (length(main_role) <= 60);

create table sbp_ref_roles (
  id bigint generated always as identity primary key,
  ref_id bigint not null,
  name text not null,
  created_at timestamptz not null default now(), created_by text not null,
  modified_at timestamptz not null default now(), modified_by text not null,
  constraint sbp_ref_roles_fk_ref foreign key (ref_id) references sbp_refs (id),
  constraint sbp_ref_roles_ck_name check (length(btrim(name)) between 1 and 60)
);
create unique index sbp_ref_roles_ref_id_name_uq on sbp_ref_roles (ref_id, lower(name));

-- A sheet of thousands of rows is checked row by row for a twin (same name, same values): the search goes by name.
create index sbp_ref_rows_ref_name_idx on sbp_ref_rows (ref_id, btrim(name));

select fnd_audit_enable('sbp_ref_roles', 'id');
