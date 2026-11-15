import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import { SbpRef, SbpRefsApiService } from '../sbp-refs.api';
import { aRef, allByTestId, byTestId, textOf } from '../sbp-testing';
import { SbpRefRolesComponent } from './ref-roles.component';

const withRoles = () =>
  aRef({
    rolesOn: true,
    roles: [
      { id: 1, name: 'где выдан', main: true },
      { id: 2, name: 'куда выдан', main: false },
    ],
  });

function render(ref: SbpRef, disabled = false) {
  const api = {
    setRolesOn: vi.fn(() => of(withRoles())),
    addRole: vi.fn(() => of(withRoles())),
    renameRole: vi.fn(() => of(withRoles())),
    deleteRole: vi.fn(() => of(aRef({ rolesOn: true }))),
    get: vi.fn(() => of(withRoles())),
  };
  TestBed.configureTestingModule({
    imports: [SbpRefRolesComponent],
    providers: [{ provide: SbpRefsApiService, useValue: api }],
  });
  const fixture = TestBed.createComponent(SbpRefRolesComponent);
  fixture.componentRef.setInput('ref', ref);
  fixture.componentRef.setInput('disabled', disabled);
  const changed: SbpRef[] = [];
  fixture.componentInstance.changed.subscribe((book) => changed.push(book));
  fixture.detectChanges();
  return { fixture, api, changed };
}

describe('SbpRefRolesComponent', () => {
  it('switches the roles on with the switch of the kit and hands the book on', () => {
    const { fixture, api, changed } = render(aRef());

    expect(textOf(byTestId(fixture, 'sbp-roles-state'))).toBe('выключены');
    fixture.debugElement.query(By.css('smt-switch')).triggerEventHandler('smtUserChange', true);
    fixture.detectChanges();

    expect(api.setRolesOn).toHaveBeenCalledWith(1, true, 1);
    expect(changed.length).toBe(1);
  });

  it('shows every role as a tag of the kit, with "rename" for all and "remove" for the added ones', () => {
    const { fixture, api } = render(withRoles());

    expect(allByTestId(fixture, 'sbp-role-name').map((tag) => [tag.tagName, textOf(tag)])).toEqual([
      ['SMT-TAG', 'где выдан'],
      ['SMT-TAG', 'куда выдан'],
    ]);
    expect(byTestId(fixture, 'sbp-role-remove-1')).toBeNull();
    const remove = byTestId(fixture, 'sbp-role-remove-2');
    expect(remove?.classList.contains('smt-button')).toBe(true);

    remove?.click();
    expect(api.deleteRole).toHaveBeenCalledWith(1, 2);
  });

  it('names a new role in a field of the kit and shows the refusal of the server', () => {
    const { fixture, api } = render(withRoles());
    api.addRole.mockReturnValueOnce(throwError(() => ({ status: 422, detail: 'Такая роль уже есть' })));

    byTestId(fixture, 'sbp-role-add')?.click();
    fixture.detectChanges();
    const input = byTestId(fixture, 'sbp-role-input') as HTMLInputElement;
    expect(input.closest('smt-input')).not.toBeNull();
    input.value = 'Куда выдан';
    input.dispatchEvent(new Event('input', { bubbles: true }));
    byTestId(fixture, 'sbp-role-save')?.click();
    fixture.detectChanges();

    expect(api.addRole).toHaveBeenCalledWith(1, 'Куда выдан');
    expect(textOf(byTestId(fixture, 'sbp-roles-errors'))).toContain('Такая роль уже есть');
  });

  it('only shows the roles to a person who may not change the book', () => {
    const { fixture } = render(withRoles(), true);

    expect(byTestId(fixture, 'sbp-role-add')).toBeNull();
    expect(byTestId(fixture, 'sbp-role-rename-1')).toBeNull();
    expect(fixture.debugElement.query(By.css('smt-switch')).componentInstance.isDisabled()).toBe(true);
  });

  it('reads the book anew and hands it on when the book was changed elsewhere', () => {
    const { fixture, api, changed } = render(aRef());
    api.setRolesOn.mockReturnValueOnce(
      throwError(() => ({ title: 'x', status: 409, code: 'revision_conflict', detail: 'changed elsewhere' })),
    );

    fixture.debugElement.query(By.css('smt-switch')).triggerEventHandler('smtUserChange', true);
    fixture.detectChanges();

    expect(api.get).toHaveBeenCalledWith(1);
    expect(changed.length).toBe(1);
    expect(textOf(byTestId(fixture, 'sbp-roles-errors'))).toContain('changed elsewhere');
    expect(textOf(byTestId(fixture, 'sbp-roles-errors'))).toContain('sbp.common.stale_refreshed');
  });
});
