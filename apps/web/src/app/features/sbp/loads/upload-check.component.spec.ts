import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ToastService } from '@core/services/toast.service';
import { SbpCheckView, SbpLoadsApiService, SbpMeasureLine } from '../sbp-loads.api';
import { aCard, aCheckView, aColumnsView, allByTestId, byTestId, permissions, settle, textOf } from '../sbp-testing';
import { SbpUploadCheckComponent } from './upload-check.component';

const noAnswer = { title: 'x', status: 400, code: 'NETWORK_ERROR', detail: 'no answer' };

const MEASURE: SbpMeasureLine = {
  letters: 'C',
  header: 'TEST sum',
  name: 'TEST sum',
  id: false,
  columns: 12,
  alone: true,
};
const OPTIONS = [{ name: 'TEST plan', id: false }];

async function render(view: SbpCheckView = aCheckView(), allowed = true, firstFails = false) {
  const check = vi.fn(() => of(view));
  if (firstFails) check.mockReturnValueOnce(throwError(() => noAnswer));
  const columns = aColumnsView({ measures: [MEASURE], measureOptions: OPTIONS });
  const card = aCard({ measures: [MEASURE], measureOptions: OPTIONS });
  const api = {
    check,
    setPeriod: vi.fn(() => of({ ...view, period: { ...view.period, selected: 'R' } })),
    loadRows: vi.fn(() => of({ ...view, status: 'loaded' as const })),
    columns: vi.fn(() => of(columns)),
    changeColumns: vi.fn(() => of(columns)),
    card: vi.fn(() => of(card)),
    setMeasure: vi.fn(() => of(card)),
    rejected: vi.fn(() => of(new Blob(['x']))),
  };
  const toast = { show: vi.fn() };
  TestBed.configureTestingModule({
    imports: [SbpUploadCheckComponent],
    providers: [
      provideRouter([]),
      permissions(allowed),
      { provide: SbpLoadsApiService, useValue: api },
      { provide: ToastService, useValue: toast },
    ],
  });
  const fixture = TestBed.createComponent(SbpUploadCheckComponent);
  fixture.componentRef.setInput('loadId', 7);
  const ready: boolean[] = [];
  fixture.componentInstance.ready.subscribe((value) => ready.push(value));
  await settle(fixture);
  return { fixture, api, toast, ready };
}

const LINK = {
  col: 'A',
  name: 'TEST district',
  by: 'code' as const,
  kindName: null,
  bookId: 1,
  bookName: 'District',
  found: 8,
  byName: 0,
  empty: 0,
  missingCount: 1,
  missingRows: 2,
  noneFound: false,
  missing: [{ code: '62', rows: 2, lostZero: false }],
};

describe('SbpUploadCheckComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('says the outcome of the check in one line of text, with no tiles and no alert', async () => {
    const { fixture, ready } = await render();

    const summary = byTestId(fixture, 'sbp-check-summary');
    expect(summary?.tagName).toBe('P');
    expect(textOf(byTestId(fixture, 'sbp-check-loaded'))).toBe('К загрузке строк: 8');
    expect(textOf(byTestId(fixture, 'sbp-check-read'))).toBe('из 10');
    expect(textOf(byTestId(fixture, 'sbp-check-rejected-count'))).toBe('не загрузится: 2');
    expect(byTestId(fixture, 'sbp-check-rejected-count')?.classList.contains('sbp-warn-text')).toBe(true);
    expect((fixture.nativeElement as HTMLElement).querySelectorAll('ui-kpi-card, smt-alert').length).toBe(0);
    expect(ready).toEqual([true]);
  });

  it('says of the total of the file that it fits, differs or has no numbers', async () => {
    const col = { col: 'B', file: 10, sum: 10, loaded: 10, rejected: 0, ok: true };
    const ok = await render(
      aCheckView({ rejectedCount: 0, rejected: [], totalCheck: { rowNo: 3, cols: [col], bad: 0 } }),
    );
    expect(textOf(byTestId(ok.fixture, 'sbp-check-total'))).toBe('итог файла сходится по показателям: 1');

    TestBed.resetTestingModule();
    const bad = await render(aCheckView({ totalCheck: { rowNo: 3, cols: [{ ...col, sum: 9, ok: false }], bad: 1 } }));
    expect(textOf(byTestId(bad.fixture, 'sbp-check-total'))).toBe('итог файла расходится: по 1 из 1');
    expect(byTestId(bad.fixture, 'sbp-check-total')?.classList.contains('sbp-danger-text')).toBe(true);

    TestBed.resetTestingModule();
    const none = await render();
    expect(byTestId(none.fixture, 'sbp-check-total')).toBeNull();
  });

  it('puts the period and the measure of the sheet in one row of fields', async () => {
    const { fixture, api } = await render();

    const row = byTestId(fixture, 'sbp-check-fields');
    expect(row?.querySelector('[data-testid="sbp-check-period"]')).not.toBeNull();
    expect(row?.querySelector('[data-testid="sbp-measure-choice"]')).not.toBeNull();
    expect(api.columns).toHaveBeenCalledWith(7);
    expect(api.card).not.toHaveBeenCalled();
    expect(byTestId(fixture, 'sbp-check-belongs')).toBeNull();

    fixture.debugElement
      .query(By.css('[data-testid="sbp-measure-choice"]'))
      .triggerEventHandler('valueChange', 'TEST plan');
    await settle(fixture);
    expect(api.changeColumns).toHaveBeenCalledWith(7, [{ letters: 'C', measure: 'TEST plan' }]);
  });

  it('shows of a loaded load when it was loaded and what it belongs to, and changes its measure', async () => {
    const { fixture, api } = await render(aCheckView({ status: 'loaded' }));

    expect(api.card).toHaveBeenCalledWith(7);
    expect(api.columns).not.toHaveBeenCalled();
    expect(textOf(byTestId(fixture, 'sbp-check-loaded'))).toBe('Загружено строк: 8');
    expect(textOf(byTestId(fixture, 'sbp-check-loaded-at'))).toMatch(/^загружено 13\.11\.2026 \d\d:05$/);
    expect(byTestId(fixture, 'sbp-check-key')?.tagName).toBe('SMT-TAG');
    expect(textOf(byTestId(fixture, 'sbp-check-key'))).toContain('Programme');
    // The key is only read here: it is changed in the side panel of the load.
    expect(byTestId(fixture, 'sbp-check-key')?.querySelector('.smt-tag__remove')).toBeNull();

    fixture.debugElement
      .query(By.css('[data-testid="sbp-measure-choice"]'))
      .triggerEventHandler('valueChange', 'TEST plan');
    await settle(fixture);
    expect(api.setMeasure).toHaveBeenCalledWith(7, 'C', 'TEST plan');

    fixture.componentInstance.refresh();
    await settle(fixture);
    expect(api.card).toHaveBeenCalledTimes(2);
  });

  it('lists the rows that are not loaded in the table of the kit', async () => {
    const { fixture } = await render();

    expect(byTestId(fixture, 'sbp-check-rejected')?.tagName).toBe('UI-LOCAL-TABLE');
    expect(allByTestId(fixture, 'sbp-check-rejected-row').length).toBe(2);
    expect(byTestId(fixture, 'sbp-check-download')?.classList.contains('smt-button')).toBe(true);
  });

  it('draws no column of dashes when no line is about a column', async () => {
    const cuts = [
      { firstRow: 10, lastRow: 21, title: ['TEST'] },
      { firstRow: 23, lastRow: 41, title: ['TEST'] },
    ];
    const { fixture } = await render(aCheckView({ rejectedCount: 0, rejected: [], cuts, cut: 1, otherCutRows: 19 }));

    expect(textOf(byTestId(fixture, 'sbp-check-what'))).toBe('срез 2 (строки 23–41)');
    expect(byTestId(fixture, 'sbp-check-line')).toBeNull();
  });

  it('offers one button "fix" with a menu for a link reports may not need, and one button to add a code', async () => {
    const { fixture, api } = await render(aCheckView({ links: [LINK] }));

    expect(allByTestId(fixture, 'sbp-check-line').length).toBe(2);
    expect(allByTestId(fixture, 'sbp-check-what').map((cell) => textOf(cell))).toEqual([
      'в справочнике «District» не найдено значений: 1',
      'кода «62» нет в справочнике «District»',
    ]);
    const fix = fixture.debugElement.query(By.css('[data-testid="sbp-check-fix"]'));
    expect(fix.name).toBe('smt-dropdown-button');
    expect((fix.componentInstance.items() as { id: string }[]).map((item) => item.id)).toEqual(['text', 'skip']);
    expect(allByTestId(fixture, 'sbp-check-add').length).toBe(1);

    fix.triggerEventHandler('itemSelect', 'text');
    await settle(fixture);
    expect(api.changeColumns).toHaveBeenLastCalledWith(7, [{ letters: 'A', role: 'text' }]);
    fix.triggerEventHandler('itemSelect', 'skip');
    await settle(fixture);
    expect(api.changeColumns).toHaveBeenLastCalledWith(7, [{ letters: 'A', hidden: true }]);
  });

  it('picks where the period comes from in a select of the kit', async () => {
    const { fixture, api } = await render();

    const period = fixture.debugElement.query(By.css('[data-testid="sbp-check-period"]'));
    expect(period.name).toBe('smt-select');
    expect((period.componentInstance.options() as { id: string }[]).map((option) => option.id)).toEqual(['load', 'R']);
    period.triggerEventHandler('valueChange', 'R');
    await settle(fixture);

    expect(api.setPeriod).toHaveBeenCalledWith(7, 'R', 'ru');
  });

  it('asks the check anew with a quiet button "check again"', async () => {
    const { fixture, api } = await render();

    byTestId(fixture, 'sbp-check-recheck')?.click();
    await settle(fixture);

    expect(api.check).toHaveBeenCalledTimes(2);
    expect(byTestId(fixture, 'sbp-check-recheck')?.classList.contains('smt-button--ghost')).toBe(true);
  });

  it('lets a person ask for the check again when it did not come', async () => {
    const { fixture, ready } = await render(aCheckView(), true, true);

    expect(textOf(byTestId(fixture, 'sbp-check-errors'))).toContain('no answer');
    expect(byTestId(fixture, 'sbp-check-summary')).toBeNull();
    expect(ready).toEqual([false]);

    byTestId(fixture, 'sbp-check-retry')?.click();
    await settle(fixture);

    expect(byTestId(fixture, 'sbp-check-errors')).toBeNull();
    expect(byTestId(fixture, 'sbp-check-retry')).toBeNull();
    expect(byTestId(fixture, 'sbp-check-summary')).not.toBeNull();
    expect(ready).toEqual([false, true]);
  });

  it('keeps the rows ready to load when loading them got no answer', async () => {
    const { fixture, api, ready } = await render();
    api.loadRows.mockReturnValueOnce(throwError(() => noAnswer));

    fixture.componentInstance.loadRows();
    await settle(fixture);

    expect(textOf(byTestId(fixture, 'sbp-check-errors'))).toContain('no answer');
    expect(ready).toEqual([true, true]);
  });

  it('says in a toast that the rows are loaded and reads the card of the load', async () => {
    const { fixture, api, toast } = await render();
    const done: SbpCheckView[] = [];
    fixture.componentInstance.done.subscribe((view) => done.push(view));

    fixture.componentInstance.loadRows();
    await settle(fixture);

    expect(toast.show).toHaveBeenCalledWith('success', expect.stringContaining('TEST-load.xlsx'));
    expect(done.length).toBe(1);
    expect(api.card).toHaveBeenCalledWith(7);
    expect(textOf(byTestId(fixture, 'sbp-check-loaded'))).toBe('Загружено строк: 8');
  });

  it('shows the outcome when the rows were loaded by a press whose answer was lost', async () => {
    const { fixture, api, toast } = await render();
    const done: SbpCheckView[] = [];
    fixture.componentInstance.done.subscribe((view) => done.push(view));
    api.loadRows.mockReturnValueOnce(
      throwError(() => ({
        title: 'x',
        status: 422,
        code: 'validation_failed',
        detail: 'already',
        messageKey: 'error.sbp.load_already_loaded',
      })),
    );
    api.check.mockReturnValueOnce(of({ ...aCheckView(), status: 'loaded' as const }));

    fixture.componentInstance.loadRows();
    await settle(fixture);

    expect(byTestId(fixture, 'sbp-check-errors')).toBeNull();
    expect(toast.show).toHaveBeenCalledTimes(1);
    expect(done.length).toBe(1);
  });

  it('says a clean file has nothing left out and writes the outcome quietly', async () => {
    const { fixture } = await render(aCheckView({ loaded: 10, rejectedCount: 0, rejected: [] }));

    expect(byTestId(fixture, 'sbp-check-clean')).not.toBeNull();
    expect(byTestId(fixture, 'sbp-check-rejected')).toBeNull();
    expect(byTestId(fixture, 'sbp-check-rejected-count')?.classList.contains('sbp-muted')).toBe(true);
  });

  it('does not let a person who only looks change the period or the measure', async () => {
    const { fixture } = await render(aCheckView({ status: 'loaded' }), false);

    const period = fixture.debugElement.query(By.css('[data-testid="sbp-check-period"]'));
    expect(period.componentInstance.isDisabled()).toBe(true);
    expect(byTestId(fixture, 'sbp-measure-choice')).toBeNull();
    // What used to be a line of text above the check is the hint of "check again".
    expect(byTestId(fixture, 'sbp-check-recheck')?.getAttribute('title')).toContain('Строки загружены');
  });

  it('reads the check anew when the columns were changed elsewhere before the rows were loaded', async () => {
    const { fixture, api } = await render();
    const done: SbpCheckView[] = [];
    fixture.componentInstance.done.subscribe((view) => done.push(view));
    api.loadRows.mockReturnValueOnce(
      throwError(() => ({ title: 'x', status: 409, code: 'revision_conflict', detail: 'changed elsewhere' })),
    );
    const read = api.check.mock.calls.length;

    fixture.componentInstance.loadRows();
    await settle(fixture);

    expect(api.check.mock.calls.length).toBe(read + 1);
    expect(done.length).toBe(0);
    expect(textOf(byTestId(fixture, 'sbp-check-errors'))).toContain('Запись уже изменил другой пользователь');
  });

  it('draws the select of the period anew after a refused change, so it shows what the load holds', async () => {
    const { fixture, api } = await render();
    const select = (): unknown => fixture.debugElement.query(By.css('[data-testid="sbp-check-period"]')).nativeElement;
    const before = select();
    api.setPeriod.mockReturnValueOnce(
      throwError(() => ({ title: 'x', status: 422, code: 'validation_failed', detail: 'refused' })),
    );

    fixture.debugElement.query(By.css('[data-testid="sbp-check-period"]')).triggerEventHandler('valueChange', 'R');
    await settle(fixture);

    expect(textOf(byTestId(fixture, 'sbp-check-errors'))).toContain('refused');
    expect(select()).not.toBe(before);
  });

  it('writes the numbers of the outcome as numbers are read', async () => {
    const { fixture } = await render(aCheckView({ read: 123456, loaded: 12345, rejectedCount: 1111 }));

    expect(textOf(byTestId(fixture, 'sbp-check-loaded'))).toMatch(/^К загрузке строк: 12\s345$/);
    expect(textOf(byTestId(fixture, 'sbp-check-read'))).toMatch(/^из 123\s456$/);
    expect(textOf(byTestId(fixture, 'sbp-check-rejected-count'))).toMatch(/^не загрузится: 1\s111$/);
  });

  it('shows the refusal of a change of the measure and reads the check anew when the load was changed elsewhere', async () => {
    const { fixture, api } = await render();
    api.changeColumns.mockReturnValueOnce(
      throwError(() => ({ title: 'x', status: 409, code: 'revision_conflict', detail: 'changed elsewhere' })),
    );
    const read = api.check.mock.calls.length;

    fixture.debugElement
      .query(By.css('[data-testid="sbp-measure-choice"]'))
      .triggerEventHandler('valueChange', 'TEST plan');
    await settle(fixture);

    expect(api.check.mock.calls.length).toBe(read + 1);
    expect(textOf(byTestId(fixture, 'sbp-check-errors'))).toContain('Запись уже изменил другой пользователь');
    const period = fixture.debugElement.query(By.css('[data-testid="sbp-check-period"]'));
    expect(period.componentInstance.isDisabled()).toBe(false);
  });

  it('reads the measures once a check that was blocked at first comes unblocked', async () => {
    const { fixture, api } = await render(aCheckView({ blocked: 'all_hidden' }));

    expect(api.columns).not.toHaveBeenCalled();
    expect(byTestId(fixture, 'sbp-check-blocked')).not.toBeNull();
    api.check.mockReturnValueOnce(of(aCheckView()));
    fixture.componentInstance['recheck']();
    await settle(fixture);

    expect(api.columns).toHaveBeenCalledWith(7);
    expect(byTestId(fixture, 'sbp-measure-choice')).not.toBeNull();
  });
});
