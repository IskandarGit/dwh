import { TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { SbpRef, SbpRefsApiService } from '../sbp-refs.api';
import { aRef, settle, textOf } from '../sbp-testing';
import { SbpRefSetupComponent } from './ref-setup.component';

/** The window is drawn over the page, outside the component. */
const inWindow = (id: string) => document.body.querySelector<HTMLElement>(`[data-testid="${id}"]`);

const withRoles = () =>
  aRef({
    rolesOn: true,
    roles: [
      { id: 0, name: 'Район офиса', main: true },
      { id: 2, name: 'Район заёмщика', main: false },
    ],
  });

function type(input: HTMLInputElement, text: string): void {
  input.value = text;
  input.dispatchEvent(new Event('input', { bubbles: true }));
}

async function render(canEdit = true, book: SbpRef = aRef()) {
  const api = {
    list: vi.fn(() => of([])),
    update: vi.fn(() => of(aRef({ name: 'Банки' }))),
  };
  TestBed.configureTestingModule({
    imports: [SbpRefSetupComponent],
    providers: [{ provide: SbpRefsApiService, useValue: api }],
  });
  const fixture = TestBed.createComponent(SbpRefSetupComponent);
  fixture.componentRef.setInput('ref', book);
  fixture.componentRef.setInput('open', true);
  fixture.componentRef.setInput('canEdit', canEdit);
  const saved: SbpRef[] = [];
  let closed = 0;
  fixture.componentInstance.saved.subscribe((book) => saved.push(book));
  fixture.componentInstance.closed.subscribe(() => closed++);
  await settle(fixture);
  return { fixture, api, saved, closed: () => closed };
}

describe('SbpRefSetupComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('opens the window of the kit with the fields of the kit and its row of buttons', async () => {
    await render();

    const body = inWindow('sbp-setup');
    expect(body?.closest('.smt-dialog')).not.toBeNull();
    expect((inWindow('sbp-setup-name') as HTMLInputElement).value).toBe('Bank');
    expect(body?.querySelectorAll('smt-control').length).toBe(2);
    expect(body?.querySelectorAll('label:not(.smt-control__label)').length).toBe(0);
    expect(inWindow('sbp-setup-actions')?.tagName).toBe('UI-FORM-ACTIONS');
  });

  it('saves the name and the columns and hands the saved book on', async () => {
    const { fixture, api, saved } = await render();

    const name = inWindow('sbp-setup-name') as HTMLInputElement;
    name.value = 'Банки';
    name.dispatchEvent(new Event('input', { bubbles: true }));
    inWindow('sbp-setup-actions')?.querySelector<HTMLElement>('[data-testid="form-submit"]')?.click();
    await settle(fixture);

    expect(api.update).toHaveBeenCalledWith(1, expect.objectContaining({ name: 'Банки', lockVersion: 1 }));
    expect(saved.map((book) => book.name)).toEqual(['Банки']);
  });

  it('has one "Save": a renamed role, a new role and the name of the book go in one request', async () => {
    const { fixture, api } = await render(true, withRoles());

    expect(inWindow('sbp-role-save')).toBeNull();
    expect(document.body.querySelectorAll('[data-testid="sbp-setup-actions"] [data-testid="form-submit"]').length).toBe(
      1,
    );
    type(inWindow('sbp-role-input-1') as HTMLInputElement, 'Район заёмщика');
    inWindow('sbp-role-add')?.click();
    await settle(fixture);
    type(inWindow('sbp-role-input-2') as HTMLInputElement, 'Район выдачи');
    type(inWindow('sbp-setup-name') as HTMLInputElement, 'Район');
    expect(api.update).not.toHaveBeenCalled();
    inWindow('sbp-setup-actions')?.querySelector<HTMLElement>('[data-testid="form-submit"]')?.click();
    await settle(fixture);

    expect(api.update).toHaveBeenCalledTimes(1);
    expect(api.update).toHaveBeenCalledWith(
      1,
      expect.objectContaining({
        name: 'Район',
        lockVersion: 1,
        roles: {
          enabled: true,
          mainName: 'Район офиса',
          added: [
            { id: 2, name: 'Район заёмщика' },
            { id: null, name: 'Район выдачи' },
          ],
        },
      }),
    );
  });

  it('keeps what was typed in the roles when the server refuses the save', async () => {
    const { fixture, api, saved } = await render(true, withRoles());
    api.update.mockReturnValueOnce(throwError(() => ({ status: 422, detail: 'Такая роль уже есть' })));

    type(inWindow('sbp-role-input-1') as HTMLInputElement, 'Район офиса');
    inWindow('sbp-setup-actions')?.querySelector<HTMLElement>('[data-testid="form-submit"]')?.click();
    await settle(fixture);

    expect(saved.length).toBe(0);
    expect(textOf(inWindow('sbp-setup-errors'))).toContain('Такая роль уже есть');
    expect((inWindow('sbp-role-input-1') as HTMLInputElement).value).toBe('Район офиса');
  });

  it('drops the typed roles with "Cancel": the next opening starts from the saved book', async () => {
    const { fixture, api, closed } = await render(true, withRoles());

    type(inWindow('sbp-role-input-1') as HTMLInputElement, 'другое имя');
    inWindow('sbp-setup-actions')?.querySelector<HTMLElement>('[data-testid="form-cancel"]')?.click();
    await settle(fixture);
    expect(closed()).toBe(1);
    expect(api.update).not.toHaveBeenCalled();

    fixture.componentRef.setInput('open', false);
    await settle(fixture);
    fixture.componentRef.setInput('open', true);
    await settle(fixture);
    expect((inWindow('sbp-role-input-1') as HTMLInputElement).value).toBe('Район заёмщика');
  });

  it('keeps the window open with the words of the server when the book is not saved', async () => {
    const { fixture, api, saved } = await render();
    api.update.mockReturnValueOnce(throwError(() => ({ status: 422, detail: 'Название занято' })));

    inWindow('sbp-setup-actions')?.querySelector<HTMLElement>('[data-testid="form-submit"]')?.click();
    await settle(fixture);

    expect(saved.length).toBe(0);
    expect(textOf(inWindow('sbp-setup-errors'))).toContain('Название занято');
  });

  it('lets a person who may not change the book only close the window', async () => {
    const { fixture, api, closed } = await render(false);

    const actions = inWindow('sbp-setup-actions');
    expect(actions?.querySelector('[data-testid="form-cancel"]')).toBeNull();
    expect(textOf(actions?.querySelector('[data-testid="form-submit"]'))).toBe('Закрыть');
    actions?.querySelector<HTMLElement>('[data-testid="form-submit"]')?.click();
    await settle(fixture);

    expect(api.update).not.toHaveBeenCalled();
    expect(closed()).toBe(1);
  });
});
