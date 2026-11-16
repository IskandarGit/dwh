set lock_timeout = '2s';
set statement_timeout = '60s';

-- The rights of the data loads and of the reports of module sbp, apart from the tables they open (V242, V250):
-- a migration file either changes the structure or fills rows, not both.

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
