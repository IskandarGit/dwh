import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { describe, expect, it } from 'vitest';
import { allByTestId, byTestId, textOf } from '../sbp-testing';
import { SbpRefRolesComponent } from './ref-roles.component';
import { SbpRolesDraft } from './sbp-ref-draft';

const withRoles = (): SbpRolesDraft => ({
  on: true,
  roles: [
    { id: 0, name: 'где выдан', main: true },
    { id: 2, name: 'куда выдан', main: false },
  ],
});

const off = (): SbpRolesDraft => ({ on: false, roles: [{ id: 0, name: '', main: true }] });

function render(draft: SbpRolesDraft, disabled = false) {
  TestBed.configureTestingModule({ imports: [SbpRefRolesComponent] });
  const fixture = TestBed.createComponent(SbpRefRolesComponent);
  fixture.componentRef.setInput('draft', draft);
  fixture.componentRef.setInput('disabled', disabled);
  fixture.detectChanges();
  return { fixture, now: () => fixture.componentInstance.draft() };
}

function type(input: HTMLInputElement, text: string): void {
  input.value = text;
  input.dispatchEvent(new Event('input', { bubbles: true }));
}

describe('SbpRefRolesComponent', () => {
  it('switches the roles on in the draft with the switch of the kit and sends nothing', () => {
    const { fixture, now } = render(off());

    expect(textOf(byTestId(fixture, 'sbp-roles-state'))).toBe('выключены');
    fixture.debugElement.query(By.css('smt-switch')).triggerEventHandler('smtUserChange', true);
    fixture.detectChanges();

    expect(now().on).toBe(true);
    expect(textOf(byTestId(fixture, 'sbp-roles-state'))).toBe('включены');
  });

  it('shows every role as a field of the kit; only an added role has "remove"', () => {
    const { fixture, now } = render(withRoles());

    const first = byTestId(fixture, 'sbp-role-input-0') as HTMLInputElement;
    expect(first.closest('smt-input')).not.toBeNull();
    expect([first.value, (byTestId(fixture, 'sbp-role-input-1') as HTMLInputElement).value]).toEqual([
      'где выдан',
      'куда выдан',
    ]);
    expect(byTestId(fixture, 'sbp-role-remove-0')).toBeNull();
    const remove = byTestId(fixture, 'sbp-role-remove-1');
    expect(remove?.classList.contains('smt-button')).toBe(true);

    remove?.click();
    fixture.detectChanges();
    expect(now().roles.map((role) => role.name)).toEqual(['где выдан']);
  });

  it('has no "Save" of its own: a renamed and a new role stay in the draft', () => {
    const { fixture, now } = render(withRoles());

    type(byTestId(fixture, 'sbp-role-input-1') as HTMLInputElement, 'Район заёмщика');
    byTestId(fixture, 'sbp-role-add')?.click();
    fixture.detectChanges();
    type(byTestId(fixture, 'sbp-role-input-2') as HTMLInputElement, 'Район выдачи');
    fixture.detectChanges();

    expect(byTestId(fixture, 'sbp-role-save')).toBeNull();
    expect(now().roles).toEqual([
      { id: 0, name: 'где выдан', main: true },
      { id: 2, name: 'Район заёмщика', main: false },
      { id: null, name: 'Район выдачи', main: false },
    ]);
  });

  it('keeps the added roles in the draft while the roles are switched off, and names them', () => {
    const { fixture, now } = render({ ...withRoles(), on: false });

    expect(textOf(byTestId(fixture, 'sbp-roles-kept'))).toContain('«куда выдан»');
    expect(now().roles.length).toBe(2);
  });

  it('only shows the roles to a person who may not change the book', () => {
    const { fixture } = render(withRoles(), true);

    expect(byTestId(fixture, 'sbp-role-add')).toBeNull();
    expect(byTestId(fixture, 'sbp-role-input-0')).toBeNull();
    expect(byTestId(fixture, 'sbp-role-remove-1')).toBeNull();
    expect(allByTestId(fixture, 'sbp-role-name').map((tag) => [tag.tagName, textOf(tag)])).toEqual([
      ['SMT-TAG', 'где выдан'],
      ['SMT-TAG', 'куда выдан'],
    ]);
    expect(fixture.debugElement.query(By.css('smt-switch')).componentInstance.isDisabled()).toBe(true);
  });
});
