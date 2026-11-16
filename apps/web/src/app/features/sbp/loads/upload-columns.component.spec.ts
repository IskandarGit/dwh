import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { of, throwError } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { SbpLoadsApiService } from '../sbp-loads.api';
import { aColumnsView, aLoadColumn, allByTestId, byTestId, settle, textOf } from '../sbp-testing';
import { SbpUploadColumnsComponent } from './upload-columns.component';

async function render(view = aColumnsView()) {
  const api = {
    columns: vi.fn(() => of(view)),
    changeColumns: vi.fn(() => of({ ...view, changed: true })),
    resetColumns: vi.fn(() => of(view)),
  };
  TestBed.configureTestingModule({
    imports: [SbpUploadColumnsComponent],
    providers: [{ provide: SbpLoadsApiService, useValue: api }],
  });
  const fixture = TestBed.createComponent(SbpUploadColumnsComponent);
  fixture.componentRef.setInput('loadId', 7);
  const ready: boolean[] = [];
  fixture.componentInstance.ready.subscribe((value) => ready.push(value));
  await settle(fixture);
  return { fixture, api, ready };
}

const row = (fixture: Awaited<ReturnType<typeof render>>['fixture'], letters: string) =>
  fixture.debugElement.query(By.css(`[data-testid="sbp-cols-row"][data-letters="${letters}"]`));

describe('SbpUploadColumnsComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('draws every column in the table standard with the controls of the kit, no native control', async () => {
    const { fixture, ready } = await render();
    const root = fixture.nativeElement as HTMLElement;

    expect(byTestId(fixture, 'sbp-cols-table')?.closest('.table-card')).not.toBeNull();
    expect(allByTestId(fixture, 'sbp-cols-row').length).toBe(3);
    expect(root.querySelectorAll('select, label, textarea').length).toBe(0);
    expect(allByTestId(fixture, 'sbp-cols-what').every((select) => select.tagName === 'SMT-SELECT')).toBe(true);
    expect(byTestId(fixture, 'sbp-cols-counts')?.querySelectorAll('smt-tag').length).toBe(3);
    expect(ready).toEqual([true]);
  });

  it('says what a column is: a link to a book, a plain kind or "not loaded"', async () => {
    const { fixture, api } = await render();

    const what = row(fixture, 'B').query(By.css('[data-testid="sbp-cols-what"]'));
    const options = what.componentInstance.options() as { id: string }[];
    expect(options.map((option) => option.id)).toEqual(['ref:1', 'num', 'date', 'id', 'text', 'skip']);
    expect(what.componentInstance.value()).toBe('num');

    what.triggerEventHandler('valueChange', 'skip');
    await settle(fixture);
    expect(api.changeColumns).toHaveBeenCalledWith(7, [{ letters: 'B', hidden: true }], undefined);
    expect(byTestId(fixture, 'sbp-cols-reset')?.classList.contains('smt-button')).toBe(true);
  });

  it('puts the formula of the file before "not loaded" for a column the file works out', async () => {
    const formula = { kind: 'sum' as const, cols: ['A', 'B'], a: null, b: null, pct: false, ok: 9, rows: 10 };
    const { fixture } = await render(aColumnsView({ columns: [aLoadColumn('D', 'calc', { formula })] }));

    const options = row(fixture, 'D').query(By.css('[data-testid="sbp-cols-what"]')).componentInstance.options();
    expect((options as { id: string }[]).map((option) => option.id).slice(-2)).toEqual(['calc', 'skip']);
  });

  it('gathers the marked columns in a bar and applies one choice to all of them', async () => {
    const { fixture, api } = await render();

    expect(byTestId(fixture, 'sbp-cols-bulk')).toBeNull();
    for (const letters of ['A', 'B']) {
      row(fixture, letters)
        .query(By.css('[data-testid="sbp-cols-mark"]'))
        .triggerEventHandler('smtCheckedChange', true);
    }
    fixture.detectChanges();
    expect(textOf(byTestId(fixture, 'sbp-cols-bulk'))).toContain('(A, B)');

    fixture.debugElement
      .query(By.css('[data-testid="sbp-cols-bulk-choice"]'))
      .triggerEventHandler('valueChange', 'text');
    fixture.detectChanges();
    byTestId(fixture, 'sbp-cols-bulk-apply')?.click();
    await settle(fixture);

    expect(api.changeColumns).toHaveBeenCalledWith(
      7,
      [
        { letters: 'A', hidden: false, role: 'text' },
        { letters: 'B', hidden: false, role: 'text' },
      ],
      undefined,
    );
  });

  it('folds the columns that are not loaded away and back', async () => {
    const { fixture } = await render();

    byTestId(fixture, 'sbp-cols-fold')?.click();
    fixture.detectChanges();
    expect(allByTestId(fixture, 'sbp-cols-row').map((item) => item.dataset['letters'])).toEqual(['A', 'B']);
    expect(byTestId(fixture, 'sbp-cols-folded')).not.toBeNull();
  });

  it('offers the kinds of code of the book in "how to look for" and sends the kind chosen', async () => {
    const view = aColumnsView({
      columns: [aLoadColumn('A', 'ref:1', { kind: '33' }), aLoadColumn('B', 'ref:2')],
      books: [
        {
          id: 1,
          name: 'District',
          mainRole: '',
          rolesOn: false,
          roles: [],
          family: [1],
          kinds: [{ key: '33', name: 'Код (4 знака)' }],
        },
        { id: 2, name: 'Bank', mainRole: '', rolesOn: false, roles: [], family: [2], kinds: [] },
      ],
    });
    const { fixture, api } = await render(view);

    const by = row(fixture, 'A').query(By.css('[data-testid="sbp-cols-by"]'));
    expect(
      by.componentInstance.options().map((option: { id: string; label: string }) => [option.id, option.label]),
    ).toEqual([
      ['code', 'по основному коду'],
      ['kind:33', 'по коду «Код (4 знака)»'],
      ['name', 'по названию'],
    ]);
    expect(by.componentInstance.value()).toBe('kind:33');
    const plain = row(fixture, 'B').query(By.css('[data-testid="sbp-cols-by"]'));
    expect(plain.componentInstance.options().map((option: { id: string }) => option.id)).toEqual(['code', 'name']);

    by.triggerEventHandler('valueChange', 'code');
    await settle(fixture);
    expect(api.changeColumns).toHaveBeenLastCalledWith(7, [{ letters: 'A', by: 'code', kind: '' }], undefined);

    plain.triggerEventHandler('valueChange', 'name');
    await settle(fixture);
    expect(api.changeColumns).toHaveBeenLastCalledWith(7, [{ letters: 'B', by: 'name' }], undefined);
  });

  it('shows the refusal of the server in an alert of the kit and changes nothing', async () => {
    const { fixture, api } = await render();
    api.changeColumns.mockReturnValueOnce(throwError(() => ({ status: 422, detail: 'Так нельзя' })));
    const before: unknown = row(fixture, 'A').nativeElement;

    row(fixture, 'A').query(By.css('[data-testid="sbp-cols-req"]')).triggerEventHandler('smtCheckedChange', false);
    await settle(fixture);

    expect(byTestId(fixture, 'sbp-cols-errors')?.tagName).toBe('SMT-ALERT');
    expect(textOf(byTestId(fixture, 'sbp-cols-errors'))).toContain('Так нельзя');
    expect(allByTestId(fixture, 'sbp-cols-row').length).toBe(3);
    // The rows are drawn anew: a field shows what the load holds, not the refused input.
    expect(row(fixture, 'A').nativeElement).not.toBe(before);
  });
});
