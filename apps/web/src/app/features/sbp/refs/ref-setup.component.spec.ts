import { TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { SbpRef, SbpRefsApiService } from '../sbp-refs.api';
import { aRef, settle, textOf } from '../sbp-testing';
import { SbpRefSetupComponent } from './ref-setup.component';

/** The window is drawn over the page, outside the component. */
const inWindow = (id: string) => document.body.querySelector<HTMLElement>(`[data-testid="${id}"]`);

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

  it('has no list of roles: the names of the fields are written where a file is tied to the book', async () => {
    const { fixture } = await render();

    expect((fixture.nativeElement as HTMLElement).querySelector('app-sbp-ref-roles')).toBeNull();
    expect((fixture.nativeElement as HTMLElement).querySelector('[data-testid="sbp-roles-on"]')).toBeNull();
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
