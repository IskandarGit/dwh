import { TestBed } from '@angular/core/testing';
import { I18nService } from '@core/services/i18n.service';
import { afterEach, describe, expect, it } from 'vitest';
import { allByTestId, byTestId, settle, textOf } from '../sbp-testing';
import { SbpCellAsked, SbpReportTableComponent } from './report-table.component';
import { SbpReportSpec, SbpTableView } from './sbp-reports.api';
import { aSpec, aTable } from './sbp-reports-testing';

async function render(table: SbpTableView | null = aTable(), hasLoads = true, spec: SbpReportSpec = aSpec()) {
  TestBed.configureTestingModule({ imports: [SbpReportTableComponent] });
  const fixture = TestBed.createComponent(SbpReportTableComponent);
  fixture.componentRef.setInput('table', table);
  fixture.componentRef.setInput('spec', spec);
  fixture.componentRef.setInput('name', 'By districts');
  fixture.componentRef.setInput('hasLoads', hasLoads);
  const asked: SbpCellAsked[] = [];
  fixture.componentInstance.asked.subscribe((cell) => asked.push(cell));
  await settle(fixture);
  return { fixture, asked };
}

const clean = (text: string) => text.replace(/\s/g, ' ');

/** The word of the total, as the dictionary of the screen has it. */
const totalWord = () => TestBed.inject(I18nService).translate('sbp.reports.total');

describe('SbpReportTableComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('draws the head in two rows: the columns of the table, and under each its values', async () => {
    const { fixture } = await render();

    const head = fixture.nativeElement.querySelectorAll('thead tr');
    expect([...head[0].querySelectorAll('th')].map((th) => textOf(th))).toEqual([
      'District',
      'January 2026',
      totalWord(),
    ]);
    expect(head[0].querySelectorAll('th')[0].getAttribute('rowspan')).toBe('2');
    expect(head[0].querySelectorAll('th')[1].getAttribute('colspan')).toBe('3');
    expect(head[1].querySelectorAll('th').length).toBe(6);
    expect(textOf(byTestId(fixture, 'sbp-rpt-title'))).toBe('By districts');
  });

  it('writes under the name of the report what periods its data is of', async () => {
    const { fixture } = await render();
    expect(textOf(byTestId(fixture, 'sbp-rpt-period'))).toBe('January 2026');
    TestBed.resetTestingModule();

    const none = await render(aTable({ periodLine: '' }));
    expect(byTestId(none.fixture, 'sbp-rpt-period')).toBeNull();
  });

  it('draws the head in one row when no cut lies on the columns', async () => {
    const table = aTable({ cols: [{ key: '__total', label: '', labels: [], sub: false }] });
    const { fixture } = await render(table, true, aSpec({ cols: [] }));

    const head = fixture.nativeElement.querySelectorAll('thead tr');
    expect(head.length).toBe(1);
    expect([...head[0].querySelectorAll('th')].map((th) => textOf(th))).toEqual([
      'District',
      'Plan',
      'Fact',
      'Fact / Plan, %',
    ]);
  });

  it('puts the total first, marks a row of what is not set, and writes numbers as the reader does', async () => {
    const { fixture } = await render();

    const rows = allByTestId(fixture, 'sbp-rpt-row');
    expect(rows.map((row) => row.getAttribute('data-kind'))).toEqual(['grand', 'plain', 'plain']);
    expect(textOf(rows[0].querySelector('th'))).toBe(totalWord());
    expect(rows[2].classList.contains('sbp-rpt-table__miss')).toBe(true);
    const cells = [...rows[2].querySelectorAll('td')].map((cell) => clean(textOf(cell)));
    expect(cells.slice(0, 3)).toEqual(['200', '150', '75,0 %']);
    expect(rows[1].querySelectorAll('.sbp-rpt-table__zero').length).toBe(4);
    expect(rows[1].querySelectorAll('.sbp-rpt-table__totalcol').length).toBe(3);
  });

  it('gives every column its width and keeps the head, the total and the labels in place', async () => {
    const { fixture } = await render();

    const table = byTestId(fixture, 'sbp-rpt-table')!;
    const widths = [...table.querySelectorAll('col')].map((col) => parseFloat((col as HTMLElement).style.width));
    expect(widths.length).toBe(7);
    expect(widths.every((width) => width > 0)).toBe(true);
    expect(parseFloat(table.style.width)).toBe(widths.reduce((one, other) => one + other, 0));
    const label = table.querySelector('thead th')!;
    expect(label.classList.contains('sbp-rpt-table__stuck')).toBe(true);
    expect((label as HTMLElement).style.left).toBe('0px');
    expect(table.querySelectorAll('tbody th.sbp-rpt-table__stuck').length).toBe(3);
  });

  it('gives every cut of the rows a column of labels and writes a repeated label once', async () => {
    const SEP = '\u0001';
    const table = aTable({
      rowHeads: ['Bank', 'Branch', 'District'],
      lines: [
        { key: '__total', kind: 'total', labels: ['Total', '', ''], miss: false, cells: [[6, 3, 50]] },
        {
          key: ['A', '1', 'N'].join(SEP),
          kind: 'row',
          labels: ['Bank A', 'Branch 1', 'North'],
          miss: false,
          cells: [[1, 1, 100]],
        },
        {
          key: ['A', '1', 'S'].join(SEP),
          kind: 'row',
          labels: ['Bank A', 'Branch 1', 'South'],
          miss: false,
          cells: [[5, 2, 40]],
        },
      ],
      cols: [{ key: '__total', label: '', labels: [], sub: false }],
    });
    const rows = [
      { t: 'level' as const, dim: '1' },
      { t: 'level' as const, dim: '2' },
      { t: 'level' as const, dim: '5' },
    ];
    const { fixture } = await render(table, true, aSpec({ rows, cols: [], subRows: false }));

    const head = fixture.nativeElement.querySelector('thead tr');
    expect([...head.querySelectorAll('th')].slice(0, 3).map((th) => textOf(th))).toEqual([
      'Bank',
      'Branch',
      'District',
    ]);
    const drawn = allByTestId(fixture, 'sbp-rpt-row');
    expect(drawn[0].querySelector('th')!.getAttribute('colspan')).toBe('3');
    const labels = (row: HTMLElement) =>
      [...row.querySelectorAll('.sbp-rpt-table__lbl')].map((cell) => textOf(cell as HTMLElement));
    expect(labels(drawn[1])).toEqual(['Bank A', 'Branch 1', 'North']);
    expect(labels(drawn[2])).toEqual(['', '', 'South']);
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
