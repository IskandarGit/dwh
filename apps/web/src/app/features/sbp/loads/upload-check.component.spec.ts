import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ToastService } from '@core/services/toast.service';
import { SMTTooltipDirective } from '@shared/ui-kit/directives/tooltip/tooltip.directive';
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

function tipOf(fixture: ComponentFixture<unknown>, testId: string): string {
  return fixture.debugElement
    .query(By.css(`[data-testid="${testId}"]`))
    .injector.get(SMTTooltipDirective)
    .text();
}

/** Where the parts of the step stand from the top, by the order of their elements. */
function order(fixture: ComponentFixture<unknown>, testIds: string[]): string[] {
  const all = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('[data-testid]'));
  return [...testIds].sort(
    (a, b) =>
      all.findIndex((element) => element.getAttribute('data-testid') === a) -
      all.findIndex((element) => element.getAttribute('data-testid') === b),
  );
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

  it('stands from the top: the fields, the tables of the errors under tabs, the lines of the outcome', async () => {
    const { fixture, ready } = await render(aCheckView({ links: [LINK] }));

    expect(order(fixture, ['sbp-check-outcome', 'sbp-check-tabs', 'sbp-check-fields'])).toEqual([
      'sbp-check-fields',
      'sbp-check-tabs',
      'sbp-check-outcome',
    ]);
    expect(textOf(byTestId(fixture, 'sbp-check-loaded'))).toBe('Загрузятся 8 строк');
    expect(textOf(byTestId(fixture, 'sbp-check-rejected-count'))).toBe('Не загрузятся 2 строки');
    // The old line "to load: 8 of 10 · will not load: 2" and the table "not loaded" are gone.
    expect(byTestId(fixture, 'sbp-check-summary')).toBeNull();
    expect(byTestId(fixture, 'sbp-check-read')).toBeNull();
    expect((fixture.nativeElement as HTMLElement).querySelectorAll('ui-kpi-card').length).toBe(0);
    expect(ready).toEqual([true]);
  });

  it('shows a clean sheet with no table at all: the fields and the outcome only', async () => {
    const { fixture } = await render(aCheckView({ loaded: 10, rejectedCount: 0, rejected: [] }));

    expect((fixture.nativeElement as HTMLElement).querySelector('ui-local-table, smt-tab-bar')).toBeNull();
    expect(byTestId(fixture, 'sbp-check-download')).toBeNull();
    const first = byTestId(fixture, 'sbp-check-out-load')?.querySelector('p') ?? null;
    expect(textOf(first).replace(/\s+/g, ' ')).toBe('Загрузятся 10 строк · ошибок нет');
    expect(byTestId(fixture, 'sbp-check-clean')).not.toBeNull();
    expect(byTestId(fixture, 'sbp-check-rejected-count')).toBeNull();
  });

  it('says in red that the total of the file differs, with the columns under "what to check"', async () => {
    const col = { col: 'B', file: 10, sum: 10, loaded: 10, rejected: 0, ok: true };
    const view = aCheckView({
      loaded: 10,
      rejectedCount: 0,
      rejected: [],
      totalCheck: { rowNo: 3, cols: [col, { ...col, col: 'C', sum: 9, ok: false }], bad: 1 },
      columnNames: { C: 'TEST April' },
    });
    const { fixture } = await render(view);

    expect(textOf(byTestId(fixture, 'sbp-check-total'))).toBe('Итог файла не сходится с суммой строк');
    expect(byTestId(fixture, 'sbp-check-total')?.classList.contains('sbp-danger-text')).toBe(true);
    expect(textOf(byTestId(fixture, 'sbp-check-out-total'))).toContain('— в 1 колонке из 2, список выше');
    expect(textOf(byTestId(fixture, 'sbp-check-to-check'))).toBe('Что проверить');
    expect(textOf(byTestId(fixture, 'sbp-check-line'))).toBe('C · TEST April');
    expect(byTestId(fixture, 'sbp-check-tabs')).toBeNull();
    expect(order(fixture, ['sbp-check-outcome', 'sbp-check-lines'])).toEqual(['sbp-check-lines', 'sbp-check-outcome']);
  });

  it('puts the period and the measure of the sheet in one row of fields, their signs at the labels', async () => {
    const { fixture, api } = await render();

    const row = byTestId(fixture, 'sbp-check-fields');
    expect(row?.querySelector('[data-testid="sbp-check-period"]')).not.toBeNull();
    expect(row?.querySelector('[data-testid="sbp-measure-choice"]')).not.toBeNull();
    const labels = Array.from(row?.querySelectorAll('.smt-control__label') ?? [], (label) => textOf(label));
    expect(labels).toEqual(['Период', 'Числа «TEST sum» в отчётах']);
    expect(tipOf(fixture, 'sbp-check-period-hint')).toContain('К какому месяцу относятся числа');
    expect(byTestId(fixture, 'sbp-check-period-hint')?.closest('.sbp-labelled__extra')).not.toBeNull();
    expect(byTestId(fixture, 'sbp-measure-alone')?.closest('.sbp-labelled__extra')).not.toBeNull();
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
    expect(textOf(byTestId(fixture, 'sbp-check-loaded'))).toBe('Загружено 8 строк');
    expect(textOf(byTestId(fixture, 'sbp-check-rejected-count'))).toBe('Не загружены 2 строки');
    expect(textOf(byTestId(fixture, 'sbp-check-loaded-at'))).toMatch(/^13\.11\.2026 \d\d:05$/);
    // What it belongs to is the third field of the row, after the period and the measure.
    expect(order(fixture, ['sbp-check-belongs', 'sbp-measure', 'sbp-check-period'])).toEqual([
      'sbp-check-period',
      'sbp-measure',
      'sbp-check-belongs',
    ]);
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

  it('lists the rows that are not loaded under the second tab, and asks the server for all of them', async () => {
    const { fixture, api } = await render(aCheckView({ links: [LINK], rejectedCount: 40 }));

    fixture.debugElement.query(By.css('[data-testid="sbp-check-tabs"]')).triggerEventHandler('valueChange', 'rows');
    await settle(fixture);

    expect(byTestId(fixture, 'sbp-check-rejected')?.tagName).toBe('UI-LOCAL-TABLE');
    expect(allByTestId(fixture, 'sbp-check-rejected-row').length).toBe(2);
    byTestId(fixture, 'sbp-check-show-all')?.click();
    await settle(fixture);
    expect(api.check).toHaveBeenLastCalledWith(7, 'ru', true);
  });

  it('makes a column a text or leaves it out by the button "fix" of its line', async () => {
    const { fixture, api } = await render(aCheckView({ links: [LINK] }));

    const fix = fixture.debugElement.query(By.css('[data-testid="sbp-check-fix"]'));
    fix.triggerEventHandler('itemSelect', 'text');
    await settle(fixture);
    expect(api.changeColumns).toHaveBeenLastCalledWith(7, [{ letters: 'A', role: 'text' }]);
    fixture.debugElement.query(By.css('[data-testid="sbp-check-fix"]')).triggerEventHandler('itemSelect', 'skip');
    await settle(fixture);
    expect(api.changeColumns).toHaveBeenLastCalledWith(7, [{ letters: 'A', hidden: true }]);
  });

  it('shows with the refusals of the check that the list could not be handed over as a file', async () => {
    const { fixture, api } = await render(aCheckView({ links: [LINK] }));
    api.rejected.mockReturnValueOnce(
      throwError(() => ({ title: 'x', status: 500, code: 'internal', detail: 'no file' })),
    );

    byTestId(fixture, 'sbp-check-download')?.click();
    await settle(fixture);

    expect(textOf(byTestId(fixture, 'sbp-check-errors'))).toContain('no file');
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

  it('asks the check anew with a quiet sign at the end of the first line of the outcome', async () => {
    const { fixture, api } = await render();

    byTestId(fixture, 'sbp-check-recheck')?.click();
    await settle(fixture);

    expect(api.check).toHaveBeenCalledTimes(2);
    expect(byTestId(fixture, 'sbp-check-recheck')?.closest('[data-testid="sbp-check-out-load"]')).not.toBeNull();
    expect(byTestId(fixture, 'sbp-check-recheck')?.classList.contains('smt-button--ghost')).toBe(true);
  });

  it('lets a person ask for the check again when it did not come', async () => {
    const { fixture, ready } = await render(aCheckView(), true, true);

    expect(textOf(byTestId(fixture, 'sbp-check-errors'))).toContain('no answer');
    expect(byTestId(fixture, 'sbp-check-outcome')).toBeNull();
    expect(ready).toEqual([false]);

    byTestId(fixture, 'sbp-check-retry')?.click();
    await settle(fixture);

    expect(byTestId(fixture, 'sbp-check-errors')).toBeNull();
    expect(byTestId(fixture, 'sbp-check-retry')).toBeNull();
    expect(byTestId(fixture, 'sbp-check-outcome')).not.toBeNull();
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
    expect(textOf(byTestId(fixture, 'sbp-check-loaded'))).toBe('Загружено 8 строк');
    expect(byTestId(fixture, 'sbp-check-loaded-at')).not.toBeNull();
    expect(byTestId(fixture, 'sbp-check-belongs')).not.toBeNull();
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

  it('does not let a person who only looks change the period or the measure', async () => {
    const { fixture } = await render(aCheckView({ status: 'loaded' }), false);

    const period = fixture.debugElement.query(By.css('[data-testid="sbp-check-period"]'));
    expect(period.componentInstance.isDisabled()).toBe(true);
    expect(byTestId(fixture, 'sbp-measure-choice')).toBeNull();
    // What used to be a line of text above the check is the hint of "check again".
    expect(tipOf(fixture, 'sbp-check-recheck')).toContain('отклонённые строки могут загрузиться');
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
    expect(byTestId(fixture, 'sbp-check-outcome')).toBeNull();
    api.check.mockReturnValueOnce(of(aCheckView()));
    fixture.componentInstance['recheck']();
    await settle(fixture);

    expect(api.columns).toHaveBeenCalledWith(7);
    expect(byTestId(fixture, 'sbp-measure-choice')).not.toBeNull();
  });
});
