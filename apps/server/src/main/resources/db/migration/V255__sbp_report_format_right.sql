set lock_timeout = '2s';
set statement_timeout = '60s';

-- The right to change how the reports of the organization look (V254): to choose the format in force and to save
-- formats under names. It is an action of the form of reports; the administrators hold it, and an administrator
-- grants it to other roles in the matrix of rights. What one saved report changes over the format of the
-- organization needs no right of its own: the owner of the report saves it with the report.
insert into md_form_actions (form_code, action, name) values
  ('sbp.reports', 'format', 'Оформление отчётов')
on conflict (form_code, action) do nothing;

insert into md_role_permissions (role_id, form_code, action)
select r.id, 'sbp.reports', 'format'
from md_roles r
where r.pcode in ('chief_admin', 'admin')
on conflict do nothing;
