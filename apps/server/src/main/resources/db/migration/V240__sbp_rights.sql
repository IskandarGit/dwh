set lock_timeout = '2s';
set statement_timeout = '60s';

-- Rights of the reference books of module sbp. "view" opens the three screens of the module, "create" makes a book,
-- "edit" changes its columns and rows, "archive" moves it to the archive and back.
insert into md_forms (code, module, name) values ('sbp.refs', 'sbp', 'Справочники') on conflict (code) do nothing;
insert into md_form_actions (form_code, action, name) values
  ('sbp.refs', 'view', 'Просмотр'),
  ('sbp.refs', 'create', 'Создание'),
  ('sbp.refs', 'edit', 'Редактирование'),
  ('sbp.refs', 'archive', 'Архив')
on conflict (form_code, action) do nothing;

insert into md_role_permissions (role_id, form_code, action)
select r.id, fa.form_code, fa.action
from md_roles r
join md_form_actions fa on fa.form_code = 'sbp.refs'
where r.pcode in ('chief_admin', 'admin')
on conflict do nothing;

-- The other built-in roles only read; an administrator grants more in the matrix of rights.
insert into md_role_permissions (role_id, form_code, action)
select r.id, 'sbp.refs', 'view'
from md_roles r
where r.pcode in ('manager', 'auditor', 'user')
on conflict do nothing;

-- The module in the registry: an administrator switches it on and off, the routes and the menu follow.
insert into md_installed_modules (code, name, description, route, is_system, status, sort_order)
values ('sbp', 'Путь SB', 'Справочники, данные и отчёты', '/sbp/refs', false, 'ACTIVE', 80)
on conflict (code) do nothing;
