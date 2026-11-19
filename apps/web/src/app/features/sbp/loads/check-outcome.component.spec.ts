import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { afterEach, describe, expect, it } from 'vitest';
import { SMTTooltipDirective } from '@shared/ui-kit/directives/tooltip/tooltip.directive';
import { SbpCheckView } from '../sbp-loads.api';
import { aCheckView, byTestId, settle, textOf } from '../sbp-testing';
import { SbpCheckOutcomeComponent } from './check-outcome.component';

const col = { col: 'C', file: 1, sum: 1, loaded: 1, rejected: 0, ok: true };
const word = { rowNo: 9, why: { kind: 'word' as const, word: 'ЖАМИ', from: 0, to: 0, nested: false } };
/** The sheet of the accepted sketch: 32 rows, 12 are loaded, the total in row 9 and a second cut of 19 rows. */
const SHEET: Partial<SbpCheckView> = {
  read: 32,
  loaded: 12,
  rejectedCount: 0,
  rejected: [],
  totals: [word],
  cuts: [
    { firstRow: 10, lastRow: 21, title: [] },
    { firstRow: 23, lastRow: 41, title: [] },
  ],
  cut: 1,
  otherCutRows: 19,
  totalCheck: { rowNo: 9, bad: 0, cols: Array.from({ length: 12 }, () => col) },
};

async function render(view: SbpCheckView, loadedAt: string | null = null) {
  TestBed.configureTestingModule({ imports: [SbpCheckOutcomeComponent] });
  const fixture = TestBed.createComponent(SbpCheckOutcomeComponent);
  fixture.componentRef.setInput('check', view);
  fixture.componentRef.setInput('loadedAt', loadedAt);
  await settle(fixture);
  return fixture;
}

/** The whole text of a line, as a person reads it. */
function lineText(fixture: ComponentFixture<unknown>, kind: string): string {
  return textOf(byTestId(fixture, `sbp-check-out-${kind}`)?.querySelector('p') ?? null).replace(/\s+/g, ' ');
}

function tipOf(fixture: ComponentFixture<unknown>, testId: string): string {
  return fixture.debugElement
    .query(By.css(`[data-testid="${testId}"]`))
    .injector.get(SMTTooltipDirective)
    .text();
}

describe('SbpCheckOutcomeComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('says of a clean sheet in two lines what is loaded and what is left out with no fault', async () => {
    const fixture = await render(aCheckView(SHEET));

    expect(byTestId(fixture, 'sbp-check-outcome')?.getAttribute('role')).toBe('status');
    expect(lineText(fixture, 'load')).toBe('Загрузятся 12 строк · ошибок нет');
    expect(lineText(fixture, 'skipped')).toBe(
      'Пропускаются 20 строк — это не ошибка: итог «ЖАМИ» (строка 9), с суммой строк сходится · срез 2 (строки 23–41)',
    );
    expect(byTestId(fixture, 'sbp-check-out-rejected')).toBeNull();
    expect(byTestId(fixture, 'sbp-check-out-total')).toBeNull();
    expect(textOf(byTestId(fixture, 'sbp-check-clean'))).toBe('ошибок нет');
    expect(byTestId(fixture, 'sbp-check-loaded')?.tagName).toBe('STRONG');
  });

  it('explains the dotted words over them: what a cut is and what the total is met in', async () => {
    const fixture = await render(aCheckView(SHEET));

    expect(byTestId(fixture, 'sbp-check-cut')?.classList.contains('sbp-dotted')).toBe(true);
    expect(tipOf(fixture, 'sbp-check-cut')).toBe(
      'Срез 2 — те же итоги в другой разбивке. На шаге 2 выбран срез 1, загружается он',
    );
    expect(tipOf(fixture, 'sbp-check-fits')).toBe('Сумма строк равна итогу файла во всех числовых колонках: 12');
  });

  it('adds a line of the rows that will not load, and the three numbers make the rows of the sheet', async () => {
    const fixture = await render(aCheckView({ ...SHEET, loaded: 7, rejectedCount: 5 }));

    expect(lineText(fixture, 'load')).toBe('Загрузятся 7 строк');
    expect(lineText(fixture, 'rejected')).toBe('Не загрузятся 5 строк — ошибки, список выше');
    expect(lineText(fixture, 'skipped')).toContain('Пропускаются 20 строк — это не ошибка');
    expect(lineText(fixture, 'skipped')).toContain('с суммой всех строк сходится — вместе с незагруженными');
    expect(byTestId(fixture, 'sbp-check-clean')).toBeNull();
    const numbers = ['loaded', 'rejected-count', 'skipped'].map((id) =>
      Number(/\d+/.exec(textOf(byTestId(fixture, `sbp-check-${id}`)))?.[0]),
    );
    expect(numbers.reduce((sum, value) => sum + value, 0)).toBe(32);
  });

  it('says in a red line that the total of the file differs from the sum of the rows', async () => {
    const cols = [...Array.from({ length: 10 }, () => col), { ...col, ok: false }, { ...col, ok: false }];
    const fixture = await render(aCheckView({ ...SHEET, totalCheck: { rowNo: 9, bad: 2, cols } }));

    expect(lineText(fixture, 'total')).toBe('Итог файла не сходится с суммой строк — в 2 колонках из 12, список выше');
    expect(byTestId(fixture, 'sbp-check-total')?.classList.contains('sbp-danger-text')).toBe(true);
    expect(lineText(fixture, 'load')).toBe('Загрузятся 12 строк');
    expect(lineText(fixture, 'skipped')).toBe(
      'Пропускаются 20 строк — это не ошибка: итог «ЖАМИ» (строка 9) · срез 2 (строки 23–41)',
    );
  });

  it('speaks of the rows as loaded once they are, with the date in the first line', async () => {
    const view = aCheckView({ ...SHEET, status: 'loaded', loaded: 7, rejectedCount: 5 });
    const fixture = await render(view, '2026-11-19T12:39:00');

    expect(lineText(fixture, 'load')).toBe('Загружено 7 строк · 19.11.2026 12:39');
    expect(textOf(byTestId(fixture, 'sbp-check-loaded-at'))).toBe('19.11.2026 12:39');
    expect(lineText(fixture, 'rejected')).toBe('Не загружено 5 строк — ошибки, список выше');
    expect(lineText(fixture, 'skipped')).toContain('Пропущено 20 строк');
  });

  it('takes the form of the words its number asks for and writes a long number as numbers are read', async () => {
    const one = await render(aCheckView({ read: 4, loaded: 1, rejectedCount: 2, rejected: [] }));
    expect(lineText(one, 'load')).toBe('Загрузится 1 строка');
    expect(lineText(one, 'rejected')).toBe('Не загрузятся 2 строки — ошибки, список выше');
    expect(lineText(one, 'skipped')).toBe('Пропускается 1 строка');

    TestBed.resetTestingModule();
    const many = await render(aCheckView({ read: 123456, loaded: 12345, rejectedCount: 1111, rejected: [] }));
    expect(textOf(byTestId(many, 'sbp-check-loaded'))).toMatch(/^Загрузятся 12\s345 строк$/);
    expect(textOf(byTestId(many, 'sbp-check-rejected-count'))).toMatch(/^Не загрузятся 1\s111 строк$/);
    expect(textOf(byTestId(many, 'sbp-check-skipped'))).toMatch(/^Пропускаются 110\s000 строк$/);
  });

  it('says that not one row will load, and names the columns the file works out itself in a grey line', async () => {
    const calc = [{ letters: 'F', name: 'TEST share', formula: null }];
    const fixture = await render(aCheckView({ read: 2, loaded: 0, rejectedCount: 2, rejected: [], calc }));

    expect(lineText(fixture, 'load')).toBe('Не загрузится ни одна строка');
    expect(lineText(fixture, 'calc')).toBe('Не загружается 1 колонка, которую файл считает сам: F · TEST share');
    expect(byTestId(fixture, 'sbp-check-calc')?.tagName).toBe('SPAN');
  });

  it('asks for the check anew by a quiet sign at the end of the first line', async () => {
    const fixture = await render(aCheckView(SHEET));
    let asked = 0;
    fixture.componentInstance.recheck.subscribe(() => asked++);

    const recheck = byTestId(fixture, 'sbp-check-recheck') as HTMLButtonElement;
    expect(recheck.closest('[data-testid="sbp-check-out-load"]')).not.toBeNull();
    expect(recheck.classList.contains('smt-button--ghost')).toBe(true);
    expect(recheck.classList.contains('smt-button--icon-only')).toBe(true);
    expect(recheck.getAttribute('aria-label')).toBe('Проверить заново');
    expect(tipOf(fixture, 'sbp-check-recheck')).toBe('Проверить заново');
    recheck.click();
    expect(asked).toBe(1);

    fixture.componentRef.setInput('disabled', true);
    fixture.componentRef.setInput('check', aCheckView({ ...SHEET, status: 'loaded' }));
    await settle(fixture);
    expect((byTestId(fixture, 'sbp-check-recheck') as HTMLButtonElement).disabled).toBe(true);
    expect(tipOf(fixture, 'sbp-check-recheck')).toContain('отклонённые строки могут загрузиться');
  });
});
