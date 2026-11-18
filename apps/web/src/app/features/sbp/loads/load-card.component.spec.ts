import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { of, throwError } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { SMT_DRAWER_DATA, SMT_DRAWER_REF } from '@shared/ui-kit/components/drawer';
import { SbpLoadsApiService } from '../sbp-loads.api';
import { aCard, allByTestId, byTestId, permissions, settle, textOf } from '../sbp-testing';
import { SbpLoadCardComponent } from './load-card.component';

async function render(allowed = true) {
  const api = {
    card: vi.fn(() => of(aCard())),
    clearKey: vi.fn(() => of(aCard({ keys: [] }))),
    keyOptions: vi.fn(() => of([{ code: '2601', name: 'TEST район' }])),
    setKey: vi.fn(() => of(aCard())),
  };
  const drawerRef = { close: vi.fn(), afterClosed: vi.fn(), componentInstance: null };
  TestBed.configureTestingModule({
    imports: [SbpLoadCardComponent],
    providers: [
      permissions(allowed),
      { provide: SbpLoadsApiService, useValue: api },
      { provide: SMT_DRAWER_DATA, useValue: { loadId: 7 } },
      { provide: SMT_DRAWER_REF, useValue: drawerRef },
    ],
  });
  const fixture = TestBed.createComponent(SbpLoadCardComponent);
  await settle(fixture);
  return { fixture, api, drawerRef };
}

describe('SbpLoadCardComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('reads the card of the load the panel is opened for and shows its facts one under another', async () => {
    const { fixture, api } = await render();

    expect(api.card).toHaveBeenCalledWith(7);
    expect(textOf(byTestId(fixture, 'sbp-card-file'))).toContain('TEST-load.xlsx');
    expect(textOf(byTestId(fixture, 'sbp-card-loaded-at'))).toMatch(/^13\.11\.2026 \d\d:05$/);
    const key = byTestId(fixture, 'sbp-card-key');
    expect(key?.tagName).toBe('SMT-TAG');
    expect(textOf(key?.querySelector('.smt-tag__label'))).toContain('Programme');
    expect(textOf(byTestId(fixture, 'sbp-card-header'))).toContain('A1');
    expect(allByTestId(fixture, 'sbp-card-column').length).toBe(1);
    // Replacing, a new period and removing stand in the menu of the wizard, the measures — in the check.
    for (const id of ['sbp-card-new-period', 'sbp-card-replace', 'sbp-card-remove', 'sbp-card-measures']) {
      expect(byTestId(fixture, id)).toBeNull();
    }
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

  it('closes the panel with "done"', async () => {
    const { fixture, drawerRef } = await render();

    byTestId(fixture, 'sbp-card-done')?.click();

    expect(drawerRef.close).toHaveBeenCalledTimes(1);
  });

  it('only shows the card to a person who may not bring files', async () => {
    const { fixture } = await render(false);

    expect(byTestId(fixture, 'sbp-card-key')?.querySelector('.smt-tag__remove')).toBeNull();
    expect(byTestId(fixture, 'sbp-card-book')).toBeNull();
  });

  it('says in words that the card did not come, whatever the refusal', async () => {
    const { fixture, api } = await render();
    api.card.mockReturnValueOnce(
      throwError(() => ({ title: 'x', status: 404, code: 'not_found', detail: 'TEST no card' })),
    );

    fixture.componentInstance['read'](7);
    await settle(fixture);

    expect(textOf(byTestId(fixture, 'sbp-card-errors'))).toContain('TEST no card');
    expect(byTestId(fixture, 'sbp-card-key')).toBeNull();
  });
});
