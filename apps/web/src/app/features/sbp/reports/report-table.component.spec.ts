import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it } from 'vitest';
import { allByTestId, byTestId, settle, textOf } from '../sbp-testing';
import { SbpCellAsked, SbpReportTableComponent } from './report-table.component';
import { SbpTableView } from './sbp-reports.api';
import { aSpec, aTable } from './sbp-reports-testing';

async function render(table: SbpTableView | null = aTable(), hasLoads = true) {
  TestBed.configureTestingModule({ imports: [SbpReportTableComponent] });
  const fixture = TestBed.createComponent(SbpReportTableComponent);
  fixture.componentRef.setInput('table', table);
  fixture.componentRef.setInput('spec', aSpec());
  fixture.componentRef.setInput('name', 'By districts');
  fixture.componentRef.setInput('hasLoads', hasLoads);
  const asked: SbpCellAsked[] = [];
  fixture.componentInstance.asked.subscribe((cell) => asked.push(cell));
  await settle(fixture);
  return { fixture, asked };
}

const clean = (text: string) => text.replace(/\s/g, ' ');

describe('SbpReportTableComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('draws the head in two rows: the columns of the table, and under each its values', async () => {
    const { fixture } = await render();

    const head = fixture.nativeElement.querySelectorAll('thead tr');
    expect([...head[0].querySelectorAll('th')].map((th) => textOf(th))).toEqual(['District', 'January 2026', 'Total']);
    expect(head[0].querySelectorAll('th')[1].getAttribute('colspan')).toBe('3');
    expect(head[1].querySelectorAll('th').length).toBe(6);
    expect(textOf(byTestId(fixture, 'sbp-rpt-title'))).toBe('By districts');
  });

  it('puts the total first, marks a row of what is not set, and writes numbers as the reader does', async () => {
    const { fixture } = await render();

    const rows = allByTestId(fixture, 'sbp-rpt-row');
    expect(rows.map((row) => row.getAttribute('data-kind'))).toEqual(['grand', 'plain', 'plain']);
    expect(rows[2].classList.contains('sbp-rpt-table__miss')).toBe(true);
    const cells = [...rows[2].querySelectorAll('td')].map((cell) => clean(textOf(cell)));
    expect(cells.slice(0, 3)).toEqual(['200', '150', '75 %']);
    expect(rows[1].querySelectorAll('.sbp-rpt-table__zero').length).toBe(4);
  });

  it('makes every number a button that asks what it is made of', async () => {
    const { fixture, asked } = await render();

    const cell = allByTestId(fixture, 'sbp-rpt-cell')[1];
    expect(cell.tagName).toBe('BUTTON');
    cell.click();

    expect(asked).toEqual([
      { rowKey: '__total', colKey: '2026-01', value: 1, title: expect.stringContaining('January 2026'), text: '150' },
    ]);
  });

  it('lists what did not fall into the rows of the report in an alert of the kit', async () => {
    const { fixture } = await render(aTable({ warnings: ['TEST-plan.xlsx: no column'] }));

    const warnings = byTestId(fixture, 'sbp-rpt-warnings');
    expect(warnings?.tagName).toBe('SMT-ALERT');
    expect(textOf(warnings)).toContain('TEST-plan.xlsx: no column');
  });

  it('says why there is no table yet', async () => {
    const noValues = await render(aTable({ error: 'no_values', lines: [], cols: [] }));
    expect(byTestId(noValues.fixture, 'sbp-rpt-table')).toBeNull();
    expect(byTestId(noValues.fixture, 'sbp-rpt-why')).not.toBeNull();
    TestBed.resetTestingModule();

    const noLoads = await render(null, false);
    expect(byTestId(noLoads.fixture, 'sbp-rpt-empty')).not.toBeNull();
  });

  it('takes the whole window and gives it back by the same button or by Escape', async () => {
    const { fixture } = await render();
    const card = byTestId(fixture, 'sbp-rpt-report')!;
    const button = byTestId(fixture, 'sbp-rpt-full')!;

    button.click();
    await settle(fixture);
    expect(card.classList.contains('sbp-rpt-report--full')).toBe(true);
    expect(button.getAttribute('aria-pressed')).toBe('true');

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    await settle(fixture);
    expect(card.classList.contains('sbp-rpt-report--full')).toBe(false);
  });
});
