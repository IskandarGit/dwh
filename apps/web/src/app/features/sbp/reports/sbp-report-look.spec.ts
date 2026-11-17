import { describe, expect, it } from 'vitest';
import {
  SbpMeasure,
  buildLook,
  decimalsOf,
  glue,
  hintOf,
  layoutLook,
  shapeKey,
  stuckLabels,
  withWidth,
} from './sbp-report-look';
import { arrangeRows } from './sbp-report-view';
import { SbpCol, SbpLine, SbpReportSpec, SbpTableView } from './sbp-reports.api';
import { SEP, aSpec, aTable } from './sbp-reports-testing';

/** Every letter is ten pixels wide, a bold one eleven: the widths of the test are counted by hand. */
const byLetters: SbpMeasure = (text, bold) => text.length * (bold ? 11 : 10);

const clean = (text: string) => text.replace(/\s/g, ' ');

function line(key: string, labels: string[], cells: (number | null)[][], kind: SbpLine['kind'] = 'row'): SbpLine {
  return { key, kind, labels, miss: false, cells };
}

function col(key: string, labels: string[], sub = false): SbpCol {
  return { key, label: sub ? 'Total: ' + labels[0] : labels.join(' · '), labels, sub };
}

/** Banks by two cuts on the columns — the program and the quarter — with the subtotals of the programs. */
function twoCuts(): { table: SbpTableView; spec: SbpReportSpec } {
  const cols = [
    col('P1' + SEP + 'Q1', ['Program 1', 'Quarter 1']),
    col('P1' + SEP + 'Q2', ['Program 1', 'Quarter 2']),
    col('P1' + SEP + '__sub', ['Program 1'], true),
    col('P2' + SEP + 'Q1', ['Program 2', 'Quarter 1']),
    col('P2' + SEP + '__sub', ['Program 2'], true),
    col('__total', []),
  ];
  const cells = (seed: number) => cols.map((_, at) => [seed + at, (seed + at) / 2]);
  const table = aTable({
    rowHeads: ['Bank'],
    lines: [line('__total', ['Total'], cells(10), 'total'), line('A', ['Bank A'], cells(1))],
    cols,
    values: ['Plan', 'Fact'],
    shortValues: ['Plan', 'Fact'],
    kinds: ['num', 'num'],
  });
  const spec = aSpec({
    rows: [{ t: 'level', dim: '1' }],
    cols: [{ t: 'level', dim: '4' }, { t: 'period' }],
    values: [
      { t: 'measure', name: 'Plan', agg: 'sum', div: 1 },
      { t: 'measure', name: 'Fact', agg: 'sum', div: 1 },
    ],
  });
  return { table, spec };
}

describe('the standard look of a report', () => {
  it('gives a count no decimals, a percent one, a ratio two, a number none while all its numbers are whole', () => {
    const rows = arrangeRows(aTable(), aSpec());
    expect(decimalsOf('cnt', 0, rows)).toBe(0);
    expect(decimalsOf('pct', 2, rows)).toBe(1);
    expect(decimalsOf('ratio', 2, rows)).toBe(2);
    expect(decimalsOf('num', 0, rows)).toBe(0);

    const fraction = aTable({ lines: [line('01', ['North'], [[100.5, 0, 0]])] });
    expect(decimalsOf('num', 0, arrangeRows(fraction, aSpec()))).toBe(2);
    expect(decimalsOf('num', 1, arrangeRows(fraction, aSpec()))).toBe(0);
  });

  it('writes every number of a value with the same decimals and tells zero and minus apart', () => {
    const table = aTable({
      lines: [line('__total', ['Total'], [[1200.5, -3, 49.525]], 'total'), line('01', ['North'], [[100, 0, null]])],
      cols: [col('__total', [])],
    });
    const look = buildLook(table, aSpec({ cols: [] }), 'ru', 'Total');

    expect(look.decimals).toEqual([2, 0, 1]);
    expect(look.rows[0].texts.map(clean)).toEqual(['1 200,50', '-3', '49,5 %']);
    expect(look.rows[1].texts.map(clean)).toEqual(['100,00', '0', '']);
    expect(look.rows[0].signs).toEqual([0, 2, 0]);
    expect(look.rows[1].signs).toEqual([0, 1, 0]);
    expect(look.longest.map(clean)).toEqual(['1 200,50', '-3', '49,5 %']);
  });

  it('draws the head in one row when no cut lies on the columns', () => {
    const table = aTable({ cols: [col('__total', [])] });
    const look = buildLook(table, aSpec({ cols: [] }), 'ru', 'Total');

    expect(look.head.length).toBe(1);
    expect(look.head[0].map((cell) => cell.text)).toEqual(['District', 'Plan', 'Fact', 'Fact / Plan, %']);
    expect(look.head[0].map((cell) => cell.type)).toEqual(['label', 'value', 'value', 'value']);
    expect(look.columns.every((column) => !column.cls.includes('totalcol'))).toBe(true);
  });

  it('draws a row of the head for the cut of the columns and joins its values under it', () => {
    const look = buildLook(aTable(), aSpec(), 'ru', 'Total');

    expect(look.head.length).toBe(2);
    expect(look.head[0].map((cell) => [cell.text, cell.colSpan, cell.rowSpan])).toEqual([
      ['District', 1, 2],
      ['January 2026', 3, 1],
      ['Total', 3, 1],
    ]);
    expect(look.head[1].length).toBe(6);
    expect(look.head[0][2].cls).toContain('sbp-rpt-table__totalcol');
    expect(look.columns[3].cls).toContain('sbp-rpt-table__sep');
    expect(look.columns[3].cls).toContain('sbp-rpt-table__totalcol');
    expect(look.columns[0].cls).toBe('num');
  });

  it('joins the columns of the first cut under its name when two cuts lie on the columns', () => {
    const { table, spec } = twoCuts();
    const look = buildLook(table, spec, 'ru', 'Total');

    expect(look.head.length).toBe(3);
    expect(look.head[0].map((cell) => [cell.text, cell.colSpan, cell.rowSpan, cell.upper])).toEqual([
      ['Bank', 1, 3, false],
      // Two quarters and the subtotal of the program, two values each.
      ['Program 1', 6, 1, true],
      ['Program 2', 4, 1, true],
      ['Total', 2, 2, false],
    ]);
    expect(look.head[1].map((cell) => cell.text)).toEqual(['Quarter 1', 'Quarter 2', 'Total', 'Quarter 1', 'Total']);
    expect(look.head[1][2].cls).toContain('sbp-rpt-table__totalcol');
    expect(look.head[2].length).toBe(12);
    // A heavier line parts the first cuts: before the second program and before the total.
    expect(look.head[0][2].cls).toContain('sbp-rpt-table__sep--heavy');
    expect(look.head[0][3].cls).toContain('sbp-rpt-table__sep--heavy');
    expect(look.head[1][1].cls).not.toContain('sbp-rpt-table__sep--heavy');
    expect(look.leaf).toEqual(['Quarter 1', 'Quarter 2', 'Total', 'Quarter 1', 'Total', 'Total']);
  });

  it('gives every cut of the rows a column of labels and writes a label once while the rows repeat it', () => {
    const table = aTable({
      rowHeads: ['Program', 'Bank', 'Branch'],
      lines: [
        line('__total', ['Total', '', ''], [[6]], 'total'),
        line(['P', 'A', '1'].join(SEP), ['Program', 'Bank A', 'Branch 1'], [[1]]),
        line(['P', 'A', '2'].join(SEP), ['Program', 'Bank A', 'Branch 2'], [[2]]),
        line(['P', 'B', '2'].join(SEP), ['Program', 'Bank B', 'Branch 2'], [[3]]),
      ],
      cols: [col('__total', [])],
      values: ['Plan'],
      shortValues: ['Plan'],
      kinds: ['num'],
    });
    const rows = [
      { t: 'level' as const, dim: '4' },
      { t: 'level' as const, dim: '1' },
      { t: 'level' as const, dim: '2' },
    ];
    const values = [{ t: 'measure' as const, name: 'Plan', agg: 'sum' as const, div: 1 }];
    const flat = buildLook(table, aSpec({ rows, cols: [], values, subRows: false }), 'ru', 'Total');

    expect(flat.heads).toEqual(['Program', 'Bank', 'Branch']);
    expect(flat.rows.map((row) => row.shown)).toEqual([
      ['Total'],
      ['Program', 'Bank A', 'Branch 1'],
      ['', '', 'Branch 2'],
      ['', 'Bank B', 'Branch 2'],
    ]);
    expect(flat.rows[0].top).toBe(true);
    expect(flat.rows[2].labels).toEqual(['Program', 'Bank A', 'Branch 2']);

    const withSubs = aTable({
      ...table,
      lines: [...table.lines, line('P' + SEP + '__sub', ['Total: Program', '', ''], [[6]], 'sub')],
    });
    const grouped = buildLook(withSubs, aSpec({ rows, cols: [], values }), 'ru', 'Total');
    expect(grouped.heads).toEqual(['Program · Bank', 'Branch']);
    expect(grouped.rows.map((row) => row.kind)).toEqual(['grand', 'group', 'nested', 'nested', 'nested']);
    expect(grouped.rows[2].shown).toEqual(['Bank A', 'Branch 1']);
    expect(grouped.rows[3].shown).toEqual(['', 'Branch 2']);
  });

  it('writes two values in full when their short names are the same', () => {
    const table = aTable({
      values: ['Fact, in thousands / Plan, %', 'Fact, in millions / Plan, %', 'Plan'],
      shortValues: ['Fact / Plan, %', 'Fact / Plan, %', 'Plan'],
    });
    const look = buildLook(table, aSpec(), 'ru', 'Total');

    expect(look.names).toEqual(['Fact, in thousands / Plan, %', 'Fact, in millions / Plan, %', 'Plan']);
    expect(look.head[1][0].hint).toBeNull();
  });

  it('makes a column as wide as its longest number or the longest word of its name', () => {
    const table = aTable({
      lines: [line('__total', ['Total'], [[1234567, 5, 50]], 'total'), line('01', ['North'], [[7, 5, 50]])],
      cols: [col('__total', [])],
      values: ['Plan', 'Fact of the long name', 'Fact / Plan, %'],
      shortValues: ['Plan', 'Fact of the long name', 'Fact / Plan, %'],
    });
    const look = buildLook(table, aSpec({ cols: [] }), 'ru', 'Total');
    const layout = layoutLook(look, byLetters);

    // "1 234 567" is nine letters, bold: 99 and the padding of 24.
    expect(layout.cols[1]).toBe(123);
    // The name is wrapped by words: the column needs its longest word only — "Fact", "long", "name".
    expect(layout.cols[2]).toBe(4 * 11 + 24);
    // "Fact / Plan, %": the slash stays with the first word, so the longest word is "Fact /".
    expect(glue('Fact / Plan, %').split(' ')).toEqual(['Fact\u00a0/', 'Plan,', '%']);
    expect(layout.cols[3]).toBe(6 * 11 + 24);
    // One column of labels is 140 at least.
    expect(layout.labels).toEqual([140]);
    expect(layout.width).toBe(layout.cols.reduce((one, other) => one + other, 0));
  });

  it('keeps a label within limits and leaves room for the head of a group of columns', () => {
    const long = 'A branch with a name that is far longer than a column of labels may be';
    const table = aTable({
      lines: [line('__total', ['Total'], [[1], [1]], 'total'), line('01', [long], [[1], [1]])],
      cols: [col('2026-01', ['September 2026']), col('__total', [])],
      values: ['N'],
      shortValues: ['N'],
      kinds: ['cnt'],
    });
    const values = [{ t: 'measure' as const, name: 'N', agg: 'count' as const, div: 1 }];
    const layout = layoutLook(buildLook(table, aSpec({ values }), 'ru', 'Total'), byLetters);

    expect(layout.labels).toEqual([340]);
    // The head "September 2026" needs room for its longest word: 9 letters bold and 22 of padding.
    expect(layout.cols[1]).toBe(9 * 11 + 22);
    expect(hintOf(long)).toBe(long);
    expect(hintOf('North')).toBeNull();
  });

  it('keeps all the columns of labels in place while they take half of the window at most, else the first', () => {
    const layout = { labels: [200, 150, 100], values: [80], cols: [200, 150, 100, 80], width: 530 };

    expect(stuckLabels(layout, 900)).toBe(3);
    expect(stuckLabels(layout, 899)).toBe(1);
    expect(stuckLabels({ labels: [340], values: [80], cols: [340, 80], width: 420 }, 300)).toBe(1);
  });

  it('takes the decimals from the format: of the value, else of its kind, else of the whole report', () => {
    const rows = arrangeRows(aTable(), aSpec());
    const format = { dec: '1', kinds: { pct: { dec: 0 } }, measures: { 'm:Fact|sum|1': { dec: 2 } } };

    expect(decimalsOf('num', 0, rows, format, 'm:Plan|sum|1')).toBe(1);
    expect(decimalsOf('num', 1, rows, format, 'm:Fact|sum|1')).toBe(2);
    expect(decimalsOf('pct', 2, rows, format, 'r:x')).toBe(0);
    expect(decimalsOf('cnt', 0, rows, format, 'l:5|uniq')).toBe(0);
    expect(decimalsOf('num', 0, rows, { dec: 'asis' }, 'm:Plan|sum|1')).toBeNull();
    expect(decimalsOf('pct', 2, rows, { dec: 'asis' }, 'r:x')).toBe(1);
    expect(decimalsOf('num', 0, rows, { dec: 'auto' }, 'm:Plan|sum|1')).toBe(0);
    expect(decimalsOf('num', 0, rows, null)).toBe(0);
  });

  it('writes a number as it is when the format asks so: two decimals at most, no zeros added', () => {
    const table = aTable();
    table.lines[1].cells[0][0] = 12.5;
    table.lines[2].cells[0][0] = 7.129;

    const look = buildLook(table, aSpec(), 'ru', 'Total', { dec: 'asis' });

    expect(look.decimals).toEqual([null, null, 1]);
    expect(look.rows[1].texts[0]).toBe('12,5');
    expect(look.rows[2].texts[0]).toBe('7,13');
    expect(look.rows[0].texts[0]).toBe('300');
  });

  it('names the rows, the values and the cuts of the columns the way a format does', () => {
    const look = buildLook(aTable(), aSpec(), 'ru', 'Total');

    expect(look.keys).toEqual(['m:Plan|sum|1', 'm:Fact|sum|1', 'r:m:Fact|sum|1/m:Plan|sum|1|%']);
    expect(look.rows.map((row) => row.key)).toEqual(['__total', '01', '__unset']);
    expect(look.colParts).toEqual([['2026-01'], []]);
    expect(look.colTotals).toEqual(['', 'total']);
    expect(look.partLabels).toEqual({ '2026-01': 'January 2026' });
    expect(look.firstRowHead).toBe('District');
  });

  it('repeats a label in every row when the format says so', () => {
    const SEP = '\u0001';
    const table = aTable({
      rowHeads: ['Bank', 'District'],
      lines: [
        { key: '__total', kind: 'total', labels: ['Total', ''], miss: false, cells: [[6, 3, 50]] },
        { key: 'A' + SEP + 'N', kind: 'row', labels: ['Bank A', 'North'], miss: false, cells: [[1, 1, 100]] },
        { key: 'A' + SEP + 'S', kind: 'row', labels: ['Bank A', 'South'], miss: false, cells: [[5, 2, 40]] },
      ],
      cols: [{ key: '__total', label: '', labels: [], sub: false }],
    });
    const spec = aSpec({
      rows: [
        { t: 'level', dim: '1' },
        { t: 'level', dim: '5' },
      ],
      cols: [],
      subRows: false,
    });

    expect(buildLook(table, spec, 'ru', 'Total').rows[2].shown).toEqual(['', 'South']);
    expect(buildLook(table, spec, 'ru', 'Total', { repeat: true }).rows[2].shown).toEqual(['Bank A', 'South']);
  });

  it('gives a column the width the format sets for it and measures a head that is not wrapped whole', () => {
    const look = buildLook(aTable(), aSpec(), 'ru', 'Total');
    const measure = (text: string) => text.length * 10;
    const usual = layoutLook(look, measure);

    const own = layoutLook(look, measure, {
      measures: { 'm:Fact|sum|1': { width: 222 } },
      labelW: { '0': { width: 77 } },
    });
    expect(own.labels).toEqual([77]);
    expect(own.values).toEqual([usual.values[0], 222, usual.values[2]]);
    expect(own.cols).toEqual([77, usual.values[0], 222, usual.values[2], usual.values[0], 222, usual.values[2]]);

    // "Fact / Plan, %" wrapped needs room for its longest word; not wrapped — for the whole of it.
    expect(layoutLook(look, measure, { wrap: false }).values[2]).toBe('Fact / Plan, %'.length * 10 + 24);
    expect(layoutLook(look, measure, { upper: true }).values[0]).toBe(Math.ceil('Plan'.length * 10 * 1.07 + 24));
  });

  it('builds the rows anew only for what of the format they depend on', () => {
    expect(shapeKey(null)).toBe('');
    expect(shapeKey({ size: 13, rowH: 30 })).toBe(shapeKey({ size: 20, grid: 'full', measures: { a: { width: 9 } } }));
    expect(shapeKey({ dec: '1' })).not.toBe(shapeKey({ dec: '2' }));
    expect(shapeKey({ repeat: true })).not.toBe(shapeKey({}));
    expect(shapeKey({ kinds: { pct: { dec: 0 } } })).not.toBe(shapeKey({ kinds: { pct: { dec: 1 } } }));
    const look = buildLook(aTable(), aSpec(), 'ru', 'Total');
    expect(withWidth({ size: 16 }, look, { kind: 'value', at: 1, width: 99 })).toEqual({
      size: 16,
      measures: { 'm:Fact|sum|1': { width: 99 } },
    });
    expect(withWidth(null, look, { kind: 'label', at: 0, width: 88 })).toEqual({ labelW: { '0': { width: 88 } } });
  });
});
