import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { SbpCheckView, SbpLoadsApiService } from '../sbp-loads.api';
import { aCheckView, allByTestId, byTestId, permissions, settle, textOf } from '../sbp-testing';
import { SbpCheckErrorsComponent, SbpCheckFix } from './check-errors.component';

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
const PROBLEM = { why: 'empty_key' as const, col: 'B', name: 'TEST office', fb: '', rows: 3, rowNos: [12, 15, 19] };
const BAD_TOTAL = {
  rowNo: 9,
  bad: 1,
  cols: [{ col: 'K', file: 1250, sum: 1190, loaded: 1190, rejected: 0, ok: false }],
};

async function render(view: SbpCheckView = aCheckView({ links: [LINK] }), allowed = true) {
  const api = { rejected: vi.fn(() => of(new Blob(['x']))) };
  TestBed.configureTestingModule({
    imports: [SbpCheckErrorsComponent],
    providers: [provideRouter([]), permissions(allowed), { provide: SbpLoadsApiService, useValue: api }],
  });
  const fixture = TestBed.createComponent(SbpCheckErrorsComponent);
  fixture.componentRef.setInput('check', view);
  await settle(fixture);
  const headers = (): string[] =>
    Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('[role="columnheader"]'), (cell) =>
      textOf(cell),
    );
  return { fixture, api, headers };
}

describe('SbpCheckErrorsComponent', () => {
  afterEach(() => {
    TestBed.resetTestingModule();
    vi.restoreAllMocks();
  });

  it('draws nothing for a clean sheet', async () => {
    const { fixture } = await render(aCheckView({ loaded: 10, rejectedCount: 0, rejected: [] }));

    expect(textOf(fixture.nativeElement as HTMLElement)).toBe('');
    expect((fixture.nativeElement as HTMLElement).querySelector('ui-local-table, smt-tab-bar, button')).toBeNull();
  });

  it('puts the two tables of the errors under the tabs of the kit, the count of the rows on the second tab', async () => {
    const { fixture, headers } = await render();

    const tabs = fixture.debugElement.query(By.css('[data-testid="sbp-check-tabs"]'));
    expect(tabs.name).toBe('smt-tab-bar');
    const buttons = Array.from((tabs.nativeElement as HTMLElement).querySelectorAll('[role="tab"]'));
    expect(buttons.map((tab) => textOf(tab).replace(/\s+/g, ' '))).toEqual(['Что исправить', 'Строки с ошибками 2']);
    expect(buttons[0].getAttribute('aria-selected')).toBe('true');
    expect(byTestId(fixture, 'sbp-check-lines')?.tagName).toBe('UI-LOCAL-TABLE');
    expect(headers()).toEqual(['Ошибка', 'Где в файле', 'Строк', '']);
    expect(byTestId(fixture, 'sbp-check-rejected')).toBeNull();
    const panel = (fixture.nativeElement as HTMLElement).querySelector('[role="tabpanel"]');
    expect(panel?.getAttribute('aria-labelledby')).toBe(buttons[0].id);
    expect(buttons[0].getAttribute('aria-controls')).toBe(panel?.id);

    tabs.triggerEventHandler('valueChange', 'rows');
    await settle(fixture);

    expect(byTestId(fixture, 'sbp-check-lines')).toBeNull();
    expect(byTestId(fixture, 'sbp-check-rejected')?.tagName).toBe('UI-LOCAL-TABLE');
    expect(allByTestId(fixture, 'sbp-check-rejected-row').length).toBe(2);
    expect(panel?.getAttribute('aria-labelledby')).toBe(buttons[1].id);
  });

  it('says what is wrong, where in the file and in how many rows, a value under the line of its column', async () => {
    const { fixture } = await render(aCheckView({ links: [LINK], problems: [PROBLEM] }));

    expect(allByTestId(fixture, 'sbp-check-what').map((cell) => textOf(cell))).toEqual([
      'в справочнике «District» нет значений: 1',
      'код «62»',
      'пустой код',
    ]);
    expect(allByTestId(fixture, 'sbp-check-line').map((cell) => textOf(cell))).toEqual([
      'A · TEST district',
      '',
      'B · TEST office · строки 12, 15, 19',
    ]);
    const child = allByTestId(fixture, 'sbp-check-what').map((cell) => cell.classList.contains('sbp-err-child'));
    expect(child).toEqual([false, true, false]);
  });

  it('offers one button "fix" with a menu for a link reports may not need, and one button to add a code', async () => {
    const { fixture } = await render();
    const fixes: SbpCheckFix[] = [];
    fixture.componentInstance.fix.subscribe((value) => fixes.push(value));

    const fix = fixture.debugElement.query(By.css('[data-testid="sbp-check-fix"]'));
    expect(fix.name).toBe('smt-dropdown-button');
    expect((fix.componentInstance.items() as { id: string }[]).map((item) => item.id)).toEqual([
      'setup',
      'text',
      'skip',
    ]);
    expect(allByTestId(fixture, 'sbp-check-add').length).toBe(1);
    expect(byTestId(fixture, 'sbp-check-add')?.getAttribute('href')).toContain(
      '/sbp/refs/1?addRow=1&code=62&fromLoad=7',
    );

    fix.triggerEventHandler('itemSelect', 'setup');
    fix.triggerEventHandler('itemSelect', 'text');
    fix.triggerEventHandler('itemSelect', 'skip');
    expect(fixes).toEqual([
      { letters: 'A', how: 'setup' },
      { letters: 'A', how: 'text' },
      { letters: 'A', how: 'skip' },
    ]);
  });

  it('gives a person who only looks no buttons, and nobody a button "fix" once the rows are loaded', async () => {
    const looks = await render(aCheckView({ links: [LINK] }), false);
    expect(byTestId(looks.fixture, 'sbp-check-fix')).toBeNull();
    expect(byTestId(looks.fixture, 'sbp-check-add')).toBeNull();

    TestBed.resetTestingModule();
    const loaded = await render(aCheckView({ status: 'loaded', links: [LINK] }));
    expect(byTestId(loaded.fixture, 'sbp-check-fix')).toBeNull();
    expect(allByTestId(loaded.fixture, 'sbp-check-add').length).toBe(1);
  });

  it('shows a total that differs with no tabs: "what to check", a column "difference" and no column of rows', async () => {
    const view = aCheckView({
      loaded: 10,
      rejectedCount: 0,
      rejected: [],
      totalCheck: BAD_TOTAL,
      columnNames: { K: 'TEST April' },
    });
    const { fixture, headers } = await render(view);

    expect(byTestId(fixture, 'sbp-check-tabs')).toBeNull();
    expect(byTestId(fixture, 'sbp-check-download')).toBeNull();
    expect(textOf(byTestId(fixture, 'sbp-check-to-check'))).toBe('Что проверить');
    expect(headers()).toEqual(['Расхождение', 'Где в файле']);
    expect(textOf(byTestId(fixture, 'sbp-check-what'))).toMatch(/^итог файла 1\s250, по строкам 1\s190 · разница −60$/);
    expect(textOf(byTestId(fixture, 'sbp-check-line'))).toBe('K · TEST April');
  });

  it('hands the list over as an Excel file named after the file of the load, from the button beside the tabs', async () => {
    const { fixture, api } = await render();
    const saved: string[] = [];
    vi.spyOn(URL, 'createObjectURL').mockReturnValue('blob:test');
    vi.spyOn(URL, 'revokeObjectURL').mockImplementation(() => undefined);
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) {
      saved.push(this.download);
    });

    const download = byTestId(fixture, 'sbp-check-download');
    expect(download?.closest('[data-testid="sbp-check-errors-head"]')).not.toBeNull();
    expect(download?.classList.contains('smt-button')).toBe(true);
    download?.click();
    await settle(fixture);

    expect(api.rejected).toHaveBeenCalledWith(7, 'ru');
    expect(saved).toEqual(['не загружено — TEST-load.xlsx']);
  });

  it('tells the check when the list could not be handed over', async () => {
    const { fixture, api } = await render();
    const problem = { title: 'x', status: 500, code: 'internal', detail: 'failed' };
    api.rejected.mockReturnValueOnce(throwError(() => problem));
    const failed: unknown[] = [];
    fixture.componentInstance.failed.subscribe((value) => failed.push(value));

    byTestId(fixture, 'sbp-check-download')?.click();
    await settle(fixture);

    expect(failed).toEqual([problem]);
    expect((byTestId(fixture, 'sbp-check-download') as HTMLButtonElement).disabled).toBe(false);
  });

  it('offers only the tab of the rows when rows are left out and no reason is listed', async () => {
    const { fixture } = await render(aCheckView());

    const tabs = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('[role="tab"]'));
    expect(tabs.map((tab) => textOf(tab).replace(/\s+/g, ' '))).toEqual(['Строки с ошибками 2']);
    expect(tabs[0].getAttribute('aria-selected')).toBe('true');
    expect(byTestId(fixture, 'sbp-check-rejected')).not.toBeNull();
    expect(byTestId(fixture, 'sbp-check-lines')).toBeNull();
  });

  it('gives the narrow columns room for their header and their button, and wraps what does not fit', async () => {
    const { fixture } = await render(aCheckView({ links: [LINK], problems: [PROBLEM] }));

    // "Where in the file" wraps: the numbers of the rows are never cut off by an ellipsis.
    const where = allByTestId(fixture, 'sbp-check-line');
    expect(where.every((cell) => cell.classList.contains('sbp-wrap'))).toBe(true);
    expect(where.some((cell) => cell.classList.contains('sbp-ellipsis'))).toBe(false);
    expect(byTestId(fixture, 'sbp-check-fix')?.classList.contains('sbp-nowrap')).toBe(true);
    expect(byTestId(fixture, 'sbp-check-add')?.classList.contains('sbp-nowrap')).toBe(true);
  });

  it('passes on the wish to see every row and returns to the first tab when no row is left out any more', async () => {
    const { fixture } = await render(aCheckView({ links: [LINK], rejectedCount: 40 }));
    let asked = 0;
    fixture.componentInstance.showAll.subscribe(() => asked++);

    fixture.debugElement.query(By.css('[data-testid="sbp-check-tabs"]')).triggerEventHandler('valueChange', 'rows');
    await settle(fixture);
    byTestId(fixture, 'sbp-check-show-all')?.click();
    expect(asked).toBe(1);

    fixture.componentRef.setInput('check', aCheckView({ loaded: 10, rejectedCount: 0, rejected: [] }));
    await settle(fixture);
    expect(byTestId(fixture, 'sbp-check-rejected')).toBeNull();
    expect(byTestId(fixture, 'sbp-check-tabs')).toBeNull();
  });
});
