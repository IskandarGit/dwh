import { TestBed } from '@angular/core/testing';
import { I18nService } from '@core/services/i18n.service';
import { afterEach, describe, expect, it } from 'vitest';
import { allByTestId, byTestId, settle, textOf } from '../sbp-testing';
import { SbpCellAsked, SbpColumnResized, SbpReportTableComponent } from './report-table.component';
import { SbpFormat, SbpTarget } from './sbp-report-format';
import { SbpReportSpec, SbpTableView } from './sbp-reports.api';
import { KEY_FACT, KEY_PLAN, aSheetFormat, aSpec, aStandard, aTable } from './sbp-reports-testing';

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

/** The table in a format, with what a person picks and drags written down. */
async function renderIn(format: SbpFormat | null, inputs: Record<string, unknown> = {}) {
  const { fixture, asked } = await render();
  fixture.componentRef.setInput('format', format);
  fixture.componentRef.setInput('standard', aStandard());
  for (const [name, value] of Object.entries(inputs)) fixture.componentRef.setInput(name, value);
  const picked: SbpTarget[][] = [];
  const resized: SbpColumnResized[] = [];
  fixture.componentInstance.picked.subscribe((targets) => picked.push(targets));
  fixture.componentInstance.resized.subscribe((column) => resized.push(column));
  await settle(fixture);
  const keys = () => picked.map((targets) => targets.map((target) => target.type + ':' + target.key));
  return { fixture, asked, picked, resized, keys };
}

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

  it('writes under the name of the report by which way a field is reached when a file has several ways', async () => {
    const { fixture } = await render();
    expect(allByTestId(fixture, 'sbp-rpt-path').length).toBe(0);
    TestBed.resetTestingModule();

    const lines = ['Region — from column «Branch» → «Office» → Region', 'District — from column «District (052)»'];
    const several = await render(aTable({ pathLines: lines }));
    expect(allByTestId(several.fixture, 'sbp-rpt-path').map((line) => textOf(line))).toEqual(lines);
    expect(allByTestId(several.fixture, 'sbp-rpt-path').every((line) => line.dataset['part'] === 'sub')).toBe(true);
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

  it('keeps what did not fall into the rows of the report out of the card of the table', async () => {
    const { fixture } = await render(aTable({ warnings: ['TEST-plan.xlsx: no column'] }));

    expect(byTestId(fixture, 'sbp-rpt-warnings')).toBeNull();
    expect(byTestId(fixture, 'sbp-rpt-table')).not.toBeNull();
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
    // The button is a sign with a name and a hint, in the head of the card with the other tools of the report.
    expect(button.classList.contains('smt-button--icon-only')).toBe(true);
    expect(button.getAttribute('aria-label')).toBeTruthy();
    expect(button.getAttribute('title')).toBeTruthy();
    expect(button.closest('.sbp-rpt-tools')?.closest('.sbp-section__head')).not.toBeNull();

    button.click();
    await settle(fixture);
    expect(card.classList.contains('sbp-rpt-report--full')).toBe(true);
    expect(button.getAttribute('aria-pressed')).toBe('true');

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    await settle(fixture);
    expect(card.classList.contains('sbp-rpt-report--full')).toBe(false);
  });

  it('draws the standard format exactly as before: no style of its own on the table or on a cell', async () => {
    const plain = await render();
    const before = byTestId(plain.fixture, 'sbp-rpt-wrap')!.innerHTML;
    TestBed.resetTestingModule();

    const { fixture } = await renderIn(aStandard());

    const wrap = byTestId(fixture, 'sbp-rpt-wrap')!;
    expect(wrap.innerHTML).toBe(before);
    expect(wrap.getAttribute('data-look')).toBe('plain');
    expect(byTestId(fixture, 'sbp-rpt-table')!.className).toBe('sbp-rpt-table');
    expect(wrap.querySelectorAll('td[style], tbody th[style*="background"]').length).toBe(0);
    expect(byTestId(fixture, 'sbp-rpt-title')!.getAttribute('style')).toBeNull();
    expect(wrap.style.backgroundColor).toBe('');
    expect(byTestId(fixture, 'sbp-rpt-title')!.parentElement!.getAttribute('style')).toBeNull();
    expect(byTestId(fixture, 'sbp-rpt-title')!.getAttribute('tabindex')).toBeNull();
    expect(byTestId(fixture, 'sbp-rpt-grip')).toBeNull();
  });

  it('paints a format with a colour of its own as a sheet: every cell in the exact colours of the format', async () => {
    const { fixture } = await renderIn(aSheetFormat());

    const wrap = byTestId(fixture, 'sbp-rpt-wrap')!;
    const table = byTestId(fixture, 'sbp-rpt-table')!;
    expect(wrap.getAttribute('data-look')).toBe('sheet');
    expect(wrap.style.backgroundColor).toBe('rgb(255, 255, 255)');
    // The name and the periods lie on the same paper: the colours of the format read in either theme.
    const names = byTestId(fixture, 'sbp-rpt-title')!.parentElement!;
    expect(names.style.backgroundColor).toBe('rgb(255, 255, 255)');
    expect(names.classList.contains('sbp-rpt-report__names--sheet')).toBe(true);
    expect([...table.classList].sort()).toEqual(['sbp-rpt-table', 'sbp-rpt-table--full', 'sbp-rpt-table--own']);
    expect(table.style.getPropertyValue('--sbp-f-row')).toBe('32px');
    expect(table.style.getPropertyValue('--sbp-f-align')).toBe('center');
    const rows = allByTestId(fixture, 'sbp-rpt-row');
    expect(rows[0].querySelector('th')!.style.backgroundColor).toBe('rgb(218, 227, 243)');
    expect(rows[0].querySelector('td')!.style.fontWeight).toBe('600');
    expect((table.querySelector('thead th') as HTMLElement).style.color).toBe('rgb(192, 0, 0)');
    // The numbers have no decimals in this format, a percent too.
    expect([...rows[2].querySelectorAll('td')].slice(0, 3).map((cell) => clean(textOf(cell)))).toEqual([
      '200',
      '150',
      '75 %',
    ]);
  });

  it('keeps the colours of the theme while only the sizes and the decimals are changed', async () => {
    const format = { ...aStandard(), rowH: 40, dec: '2', measures: { [KEY_FACT]: { dec: 1, width: 150 } } };
    const { fixture } = await renderIn(format);

    const table = byTestId(fixture, 'sbp-rpt-table')!;
    expect(byTestId(fixture, 'sbp-rpt-wrap')!.getAttribute('data-look')).toBe('themed');
    expect(table.style.getPropertyValue('--sbp-f-grid')).toBe('var(--border-subtle)');
    const rows = allByTestId(fixture, 'sbp-rpt-row');
    expect(rows[0].querySelector('th')!.getAttribute('style')).toContain('background-color: var(--primary-subtle)');
    expect([...rows[2].querySelectorAll('td')].slice(0, 3).map((cell) => clean(textOf(cell)))).toEqual([
      '200,00',
      '150,0',
      '75,0 %',
    ]);
    const widths = [...table.querySelectorAll('col')].map((col) => parseFloat((col as HTMLElement).style.width));
    expect(widths[2]).toBe(150);
    expect(widths[5]).toBe(150);
  });

  it('hides the line of the periods and lets the total scroll when the format says so', async () => {
    const { fixture } = await renderIn({ ...aStandard(), showSub: false, stickyTotal: false });

    expect(byTestId(fixture, 'sbp-rpt-period')).toBeNull();
    expect(allByTestId(fixture, 'sbp-rpt-row')[0].classList.contains('sbp-rpt-table__grand--loose')).toBe(true);
  });

  it('picks a part of the report by a click while its format is being set; a number asks nothing then', async () => {
    const { fixture, asked, keys } = await renderIn(aStandard(), { formatting: true });

    expect(byTestId(fixture, 'sbp-rpt-format-hint')).not.toBeNull();
    byTestId(fixture, 'sbp-rpt-title')!.click();
    byTestId(fixture, 'sbp-rpt-period')!.click();
    (fixture.nativeElement.querySelector('thead th') as HTMLElement).click();
    const rows = allByTestId(fixture, 'sbp-rpt-row');
    rows[0].querySelector('th')!.click();
    allByTestId(fixture, 'sbp-rpt-cell')[1].click();
    rows[2].querySelectorAll('td')[5].click();

    // Enter on what has the focus picks too; on a number it is its click that picks.
    const enter = () => new KeyboardEvent('keydown', { key: 'Enter', bubbles: true });
    allByTestId(fixture, 'sbp-rpt-cell')[1].dispatchEvent(enter());
    expect(keys().length).toBe(6);
    expect(byTestId(fixture, 'sbp-rpt-title')!.getAttribute('tabindex')).toBe('0');
    byTestId(fixture, 'sbp-rpt-title')!.dispatchEvent(enter());
    expect(keys()[6]).toEqual(['part:title']);
    keys().length = 0;

    expect(asked).toEqual([]);
    expect(keys().slice(0, 6)).toEqual([
      ['part:title'],
      ['part:sub'],
      ['part:head', 'part:label', 'labelcol:0'],
      ['part:grand', 'part:label', 'labelcol:0'],
      ['measure:' + KEY_FACT, 'kind:num', 'group:2026-01', 'part:grand'],
      ['measure:r:m:Fact|sum|1/m:Plan|sum|1|%', 'kind:pct', 'part:totalcol', 'part:row', 'part:miss', 'row:__unset'],
    ]);
  });

  it('picks nothing by a click while the format is not being set', async () => {
    const { fixture, asked, picked } = await renderIn(aStandard());

    byTestId(fixture, 'sbp-rpt-title')!.click();
    allByTestId(fixture, 'sbp-rpt-row')[0].querySelector('th')!.click();
    allByTestId(fixture, 'sbp-rpt-cell')[1].click();

    expect(picked).toEqual([]);
    expect(asked.length).toBe(1);
    expect(byTestId(fixture, 'sbp-rpt-format-hint')).toBeNull();
  });

  it('outlines the picked part with lines: a row, a column, the title', async () => {
    const grand: SbpTarget = { type: 'part', key: 'grand', label: { key: 'x' } };
    const { fixture } = await renderIn(aStandard(), { formatting: true, target: grand });
    const rows = () => allByTestId(fixture, 'sbp-rpt-row');
    expect(rows().map((row) => row.classList.contains('sbp-rpt-table__selr'))).toEqual([true, false, false]);
    expect(byTestId(fixture, 'sbp-rpt-format-hint')).toBeNull();

    fixture.componentRef.setInput('target', { type: 'measure', key: KEY_PLAN, label: { key: 'x' } });
    await settle(fixture);
    expect(rows()[0].classList.contains('sbp-rpt-table__selr')).toBe(false);
    const marked = (row: HTMLElement) =>
      [...row.querySelectorAll('td')].map((cell) => cell.classList.contains('sbp-rpt-table__selc'));
    expect(marked(rows()[1])).toEqual([true, false, false, true, false, false]);
    expect(fixture.nativeElement.querySelectorAll('thead .sbp-rpt-table__selc').length).toBe(2);

    fixture.componentRef.setInput('target', { type: 'part', key: 'title', label: { key: 'x' } });
    await settle(fixture);
    expect(byTestId(fixture, 'sbp-rpt-title')!.classList.contains('sbp-rpt-report__picked')).toBe(true);
    expect(fixture.nativeElement.querySelectorAll('.sbp-rpt-table__selc').length).toBe(0);
  });

  it('lets a column be dragged by the right edge of its head: the table follows, the page learns the width', async () => {
    const { fixture, resized } = await renderIn(aStandard(), { canResize: true });
    const table = byTestId(fixture, 'sbp-rpt-table')!;
    const width = (at: number) => parseFloat((table.querySelectorAll('col')[at] as HTMLElement).style.width);
    const grips = allByTestId(fixture, 'sbp-rpt-grip');
    // A grip on the head of the labels and on every value of every column; none on a group of columns.
    expect(grips.length).toBe(7);
    const before = width(1);
    const pointer = (type: string, x: number) => new MouseEvent(type, { clientX: x, bubbles: true });

    grips[1].dispatchEvent(pointer('pointerdown', 100));
    grips[1].dispatchEvent(pointer('pointermove', 130));
    await settle(fixture);
    expect(width(1)).toBe(before + 30);
    expect(width(4)).toBe(before + 30);
    expect(resized).toEqual([]);

    grips[1].dispatchEvent(pointer('pointerup', 130));
    expect(resized).toEqual([{ kind: 'value', at: 0, width: before + 30 }]);

    grips[0].dispatchEvent(pointer('pointerdown', 100));
    grips[0].dispatchEvent(pointer('pointermove', 9000));
    grips[0].dispatchEvent(pointer('pointerup', 9000));
    expect(resized[1]).toEqual({ kind: 'label', at: 0, width: 600 });
  });

  it('tells how wide the column of a picked part is', async () => {
    const format = { ...aStandard(), measures: { [KEY_PLAN]: { width: 144 } }, labelW: { '0': { width: 210 } } };
    const { fixture } = await renderIn(format);
    const table = fixture.componentInstance;

    expect(table.widthOf({ type: 'measure', key: KEY_PLAN, label: { key: 'x' } })).toBe(144);
    expect(table.widthOf({ type: 'labelcol', key: '0', label: { key: 'x' } })).toBe(210);
    expect(table.widthOf({ type: 'part', key: 'grand', label: { key: 'x' } })).toBeNull();
    expect(table.widthOf({ type: 'measure', key: 'm:Other|sum|1', label: { key: 'x' } })).toBeNull();
    expect(table.widthOf(null)).toBeNull();
  });
});
