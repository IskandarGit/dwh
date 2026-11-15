set lock_timeout = '2s';
set statement_timeout = '60s';

-- Module sbp: the reports a person saved. A report keeps how it is laid out — the fields on the shelves, how the
-- cuts are signed, the step of the period — and no numbers: they are counted anew from the loads and the reference
-- books every time the report is opened. A report is its owner's until the owner shares it with roles; a person
-- who holds one of those roles opens it, and only the owner changes, shares or removes it. Opening a shared report
-- gives no right to data a person has no right to. Who changed a report and when is told by the audit trail.
create table sbp_reports (
  id bigint generated always as identity primary key,
  owner_id bigint not null,
  name text not null,
  -- The name in lower case, written by the server: the base lowers Latin letters only.
  name_key text not null,
  spec jsonb not null,
  lock_version integer not null default 0,
  created_at timestamptz not null default now(),
  modified_at timestamptz not null default now(),
  constraint sbp_reports_fk_owner foreign key (owner_id) references md_users (id),
  constraint sbp_reports_ck_name check (length(btrim(name)) between 1 and 200),
  constraint sbp_reports_ck_spec check (jsonb_typeof(spec) = 'object')
);
-- One report per name for an owner: saving under the same name writes over it.
create unique index sbp_reports_owner_id_name_key_uq on sbp_reports (owner_id, name_key);

create table sbp_report_roles (
  report_id bigint not null,
  role_id bigint not null,
  constraint sbp_report_roles_pkey primary key (report_id, role_id),
  constraint sbp_report_roles_fk_report foreign key (report_id) references sbp_reports (id) on delete cascade,
  constraint sbp_report_roles_fk_role foreign key (role_id) references md_roles (id) on delete cascade
);
create index sbp_report_roles_role_id_idx on sbp_report_roles (role_id, report_id);

select fnd_audit_enable('sbp_reports', 'id');

-- Rights of the reports of module sbp. "view" opens the screen and counts a report, "edit" saves and removes own
-- reports. Sharing a report with roles follows the rule of the platform: the owner with the right to change settings.
insert into md_forms (code, module, name) values ('sbp.reports', 'sbp', 'Отчёты') on conflict (code) do nothing;
insert into md_form_actions (form_code, action, name) values
  ('sbp.reports', 'view', 'Просмотр'),
  ('sbp.reports', 'edit', 'Сохранение отчётов')
on conflict (form_code, action) do nothing;

insert into md_role_permissions (role_id, form_code, action)
select r.id, fa.form_code, fa.action
from md_roles r
join md_form_actions fa on fa.form_code = 'sbp.reports'
where r.pcode in ('chief_admin', 'admin')
on conflict do nothing;

-- The other built-in roles only read; an administrator grants more in the matrix of rights.
insert into md_role_permissions (role_id, form_code, action)
select r.id, 'sbp.reports', 'view'
from md_roles r
where r.pcode in ('manager', 'auditor', 'user')
on conflict do nothing;
