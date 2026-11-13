import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { SMTModalService } from '@shared/ui-kit/components/modal';
import { SbpLoadsApiService } from '../sbp-loads.api';
import { aCard, allByTestId, byTestId, permissions, settle, textOf } from '../sbp-testing';
import { SbpLoadCardComponent } from './load-card.component';

async function render(allowed = true) {
  const api = {
    card: vi.fn(() => of(aCard())),
    clearKey: vi.fn(() => of(aCard({ keys: [] }))),
    keyOptions: vi.fn(() => of([{ code: '2601', name: 'TEST район' }])),
    setKey: vi.fn(() => of(aCard())),
    delete: vi.fn(() => of(undefined)),
  };
  const modal = { confirm: vi.fn(() => of(true)) };
  TestBed.configureTestingModule({
    imports: [SbpLoadCardComponent],
    providers: [
      provideRouter([]),
      permissions(allowed),
      { provide: SbpLoadsApiService, useValue: api },
      { provide: SMTModalService, useValue: modal },
    ],
  });
  const fixture = TestBed.createComponent(SbpLoadCardComponent);
  fixture.componentRef.setInput('loadId', 7);
  let removed = 0;
  fixture.componentInstance.removed.subscribe(() => removed++);
  await settle(fixture);
  return { fixture, api, modal, removed: () => removed };
}

describe('SbpLoadCardComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('shows what the file belongs to as a tag of the kit and its three actions as buttons of the kit', async () => {
    const { fixture } = await render();

    const key = byTestId(fixture, 'sbp-card-key');
    expect(key?.tagName).toBe('SMT-TAG');
    expect(textOf(key?.querySelector('.smt-tag__label'))).toContain('Programme');
    for (const id of ['sbp-card-new-period', 'sbp-card-replace', 'sbp-card-remove']) {
      expect(byTestId(fixture, id)?.classList.contains('smt-button')).toBe(true);
    }
    expect(textOf(byTestId(fixture, 'sbp-card-header'))).toContain('A1');
    expect(allByTestId(fixture, 'sbp-card-column').length).toBe(1);
  });

  it('takes the tie to a row away with the cross of the tag', async () => {
    const { fixture, api } = await render();

    byTestId(fixture, 'sbp-card-key')?.querySelector<HTMLElement>('.smt-tag__remove')?.click();
    await settle(fixture);

    expect(api.clearKey).toHaveBeenCalledWith(7, 3);
    expect(byTestId(fixture, 'sbp-card-key')).toBeNull();
  });

  it('ties the file to a row chosen in two selects of the kit: the book, then its row', async () => {
    const { fixture, api } = await render();

    const book = fixture.debugElement.query(By.css('[data-testid="sbp-card-book"]'));
    expect(book.name).toBe('smt-select');
    expect((book.componentInstance.options() as { label: string }[]).map((option) => option.label)).toEqual([
      'District',
    ]);
    book.triggerEventHandler('valueChange', 4);
    await settle(fixture);
    expect(api.keyOptions).toHaveBeenCalledWith(7, 4);

    fixture.debugElement.query(By.css('[data-testid="sbp-card-row"]')).triggerEventHandler('valueChange', '2601');
    await settle(fixture);
    expect(api.setKey).toHaveBeenCalledWith(7, 4, '2601');
    expect(byTestId(fixture, 'sbp-card-row')).toBeNull();
  });

  it('removes the load after the confirmation of the kit', async () => {
    const { fixture, api, modal, removed } = await render();

    byTestId(fixture, 'sbp-card-remove')?.click();
    await settle(fixture);

    expect(modal.confirm).toHaveBeenCalledWith(expect.objectContaining({ destructive: true }));
    expect(api.delete).toHaveBeenCalledWith(7);
    expect(removed()).toBe(1);
  });

  it('only shows the card to a person who may not bring files', async () => {
    const { fixture } = await render(false);

    expect(byTestId(fixture, 'sbp-card-key')?.querySelector('.smt-tag__remove')).toBeNull();
    for (const id of ['sbp-card-book', 'sbp-card-new-period', 'sbp-card-replace', 'sbp-card-remove']) {
      expect(byTestId(fixture, id)).toBeNull();
    }
  });
});
