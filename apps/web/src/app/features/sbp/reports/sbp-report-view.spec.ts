import { describe, expect, it } from 'vitest';
import {
  arrangeRows,
  cellTitle,
  columnTints,
  formatCell,
  formatNumber,
  sourceHint,
  totalText,
} from './sbp-report-view';
import { SEP, aSource, aSpec, aTable } from './sbp-reports-testing';

describe('the look of a counted report', () => {
  it('writes a number as the language of the reader does, two decimals at most', () => {
    expect(formatNumber(1234.567, 'ru').replace(/\s/g, ' ')).toBe('1 234,57');
    expect(formatNumber(0, 'ru')).toBe('0');
  });

  it('rounds a number to hundredths the way the file for Excel does', () => {
    // 9501.675 is kept a hair under the half: the file writes 9501.67, and so does the screen.
    expect(formatNumber(9501.675, 'ru').replace(/\s/g, ' ')).toBe('9 501,67');
    expect(formatNumber(-0.004, 'ru')).toBe('0');
  });

  it('shows nothing for no value, the percent sign for a ratio in percent', () => {
    expect(formatCell({ t: 'measure', name: 'Plan' }, null, 'ru')).toBe('');
    expect(formatCell({ t: 'ratio', a: 1, b: 0, pct: true }, 97.619, 'ru')).toBe('97,62 %');
    expect(formatCell({ t: 'ratio', a: 1, b: 0, pct: false }, 0.5, 'ru')).toBe('0,5');
  });

  it('puts the total first and the rows after it when the rows have one cut', () => {
    const rows = arrangeRows(aTable(), aSpec());
    expect(rows.map((row) => row.kind)).toEqual(['grand', 'plain', 'plain']);
    expect(rows[2].miss).toBe(true);
  });

  it('puts every group under a row of its own that carries the subtotal when the rows have two cuts', () => {
    const table = aTable({
      lines: [
        { key: '__total', kind: 'total', labels: ['Total', ''], miss: false, cells: [[3]] },
        { key: 'A' + SEP + '1', kind: 'row', labels: ['Bank A', 'Branch 1'], miss: false, cells: [[1]] },
        { key: 'A' + SEP + '2', kind: 'row', labels: ['Bank A', 'Branch 2'], miss: false, cells: [[2]] },
        { key: 'A' + SEP + '__sub', kind: 'sub', labels: ['Total: Bank A', ''], miss: false, cells: [[3]] },
      ],
      cols: [{ key: '__total', label: '', sub: false }],
    });
    const spec = aSpec({
      rows: [
        { t: 'level', dim: '2' },
        { t: 'level', dim: '3' },
      ],
      cols: [],
    });

    const grouped = arrangeRows(table, spec);
    expect(grouped.map((row) => row.kind)).toEqual(['grand', 'group', 'nested', 'nested']);
    expect(grouped[1].labels).toEqual(['Bank A']);
    expect(grouped[1].line.cells).toEqual([[3]]);
    expect(grouped[2].labels).toEqual(['Branch 1']);

    const flat = arrangeRows(table, { ...spec, subRows: false });
    expect(flat.map((row) => row.kind)).toEqual(['grand', 'plain', 'plain']);
  });

  it('tints the columns in turn and leaves the totals without a tint', () => {
    const table = aTable({
      cols: [
        { key: 'a', label: 'A', sub: false },
        { key: 'b', label: 'B', sub: false },
        { key: 'x' + SEP + '__sub', label: 'Total: X', sub: true },
        { key: '__total', label: 'Total', sub: false },
      ],
    });
    expect(columnTints(table)).toEqual([1, 2, 0, 0]);
  });

  it('tells how a load took part: counted, filtered, or left out for another cut of its sheet', () => {
    expect(sourceHint(aSource({ used: 12, skipped: 3 }), true).map((part) => part.key)).toEqual([
      'sbp.reports.ui.src.used',
      'sbp.reports.ui.src.skipped',
    ]);
    expect(sourceHint(aSource(), false)[0].key).toBe('sbp.reports.ui.src.data_rows');
    expect(sourceHint(aSource({ grey: true, reasons: ['other cut'] }), true)[0]).toEqual({
      key: 'sbp.reports.ui.src.grey',
      args: { why: 'other cut' },
    });
  });

  it('tells how the sums of a load stand against the total of its file', () => {
    expect(totalText(aSource({ totalState: 'none' })).key).toBe('sbp.reports.ui.src.total_none');
    expect(totalText(aSource({ totalState: 'bad', totalBad: 1, totalCols: 3 }))).toEqual({
      key: 'sbp.reports.ui.src.total_bad',
      args: { bad: 1, n: 3 },
    });
  });

  it('names a cell by the labels of its row and of its column', () => {
    const rows = arrangeRows(aTable(), aSpec());
    expect(cellTitle(rows[0], 'January 2026', 'Total')).toBe('Total · January 2026');
    expect(cellTitle(rows[1], '', 'Total')).toBe('North');
  });
});
