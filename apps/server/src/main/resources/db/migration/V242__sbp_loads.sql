set lock_timeout = '2s';
set statement_timeout = '60s';

-- Module sbp: a load of a data file. A person brings an xlsx file, picks a sheet and says where its header is; the
-- file itself lies in the platform storage as it came and is never changed. Until the rows are loaded the load is a
-- draft: the file, the sheet and the place of the header are kept so the next step goes on from here.
create table sbp_loads (
  id bigint generated always as identity primary key,
  status text not null default 'draft',
  file_id uuid not null,           -- the file in the platform storage (module mf), as it came
  file_name text not null,
  file_sha256 text not null,
  file_size bigint not null,
  sheets jsonb not null,           -- the names of the sheets of the file, in its order
  sheet text,                      -- the chosen sheet; null — none chosen yet
  header_top integer,              -- the first row of the header, as Excel numbers it
  header_bottom integer,           -- the last row of the header, as Excel numbers it
  header_left integer,             -- the first column of the header, from 0
  created_at timestamptz not null default now(), created_by text not null,
  modified_at timestamptz not null default now(), modified_by text not null,
  constraint sbp_loads_ck_status check (status in ('draft')),
  constraint sbp_loads_ck_file_name check (length(btrim(file_name)) between 1 and 500),
  constraint sbp_loads_ck_header check (
    (header_top is null and header_bottom is null and header_left is null)
    or (sheet is not null and header_top >= 1 and header_bottom >= header_top and header_left >= 0))
);

select fnd_audit_enable('sbp_loads', 'id');

-- Rights of the data loads of module sbp. "view" opens the list of loads, "edit" brings a file and sets up its load.
insert into md_forms (code, module, name) values ('sbp.loads', 'sbp', 'Данные') on conflict (code) do nothing;
insert into md_form_actions (form_code, action, name) values
  ('sbp.loads', 'view', 'Просмотр'),
  ('sbp.loads', 'edit', 'Загрузка файлов')
on conflict (form_code, action) do nothing;

insert into md_role_permissions (role_id, form_code, action)
select r.id, fa.form_code, fa.action
from md_roles r
join md_form_actions fa on fa.form_code = 'sbp.loads'
where r.pcode in ('chief_admin', 'admin')
on conflict do nothing;

-- The other built-in roles only read; an administrator grants more in the matrix of rights.
insert into md_role_permissions (role_id, form_code, action)
select r.id, 'sbp.loads', 'view'
from md_roles r
where r.pcode in ('manager', 'auditor', 'user')
on conflict do nothing;
