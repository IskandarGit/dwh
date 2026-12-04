import { describe, expect, it } from 'vitest';
import { arrangeRows, cellTitle, formatCell, formatNumber, roundTo, sourceHint, totalText } from './sbp-report-view';
import { SEP, aSource, aSpec, aTable } from './sbp-reports-testing';

describe('the look of a counted report', () => {
  it('writes a number as the language of the reader does, two decimals at most', () => {
    expect(formatNumber(1234.567, 'ru').replace(/\s/g, ' ')).toBe('1 234,57');
    expect(formatNumber(0, 'ru')).toBe('0');
  });

  it('rounds a number the way Excel shows it: a half goes away from zero', () => {
    // 49.525 and 9501.675 are kept a hair under the half; Excel takes fifteen digits of them and rounds up.
    expect(roundTo(49.525, 2)).toBe(49.53);
    expect(roundTo(-49.525, 2)).toBe(-49.53);
    expect(roundTo(1.005, 2)).toBe(1.01);
    expect(roundTo(2.5, 0)).toBe(3);
    expect(roundTo(1e21, 2)).toBe(1e21);
    expect(formatNumber(9501.675, 'ru').replace(/\s/g, ' ')).toBe('9 501,68');
    expect(formatNumber(-0.004, 'ru')).toBe('0');
  });

  it('writes a number with as many decimals as its column has', () => {
    expect(formatNumber(1234, 'ru', 2).replace(/\s/g, ' ')).toBe('1 234,00');
    expect(formatNumber(1234.4, 'ru', 0).replace(/\s/g, ' ')).toBe('1 234');
  });

  it('shows nothing for no value, the percent sign for a ratio in percent', () => {
    expect(formatCell('num', null, 2, 'ru')).toBe('');
    expect(formatCell('pct', 97.65, 1, 'ru')).toBe('97,7 %');
    expect(formatCell('ratio', 0.5, 2, 'ru')).toBe('0,50');
    expect(formatCell('cnt', 12, 0, 'ru')).toBe('12');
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
      cols: [{ key: '__total', label: '', labels: [], sub: false }],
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

  it('marks a group of what is not set by the key of the group, not by its first row', () => {
    const table = aTable({
      lines: [
        { key: '__total', kind: 'total', labels: ['Total', ''], miss: false, cells: [[3]] },
        { key: '__unset' + SEP + '1', kind: 'row', labels: ['(not set)', 'Branch 1'], miss: true, cells: [[1]] },
        { key: '__unset' + SEP + '__sub', kind: 'sub', labels: ['Total: (not set)', ''], miss: false, cells: [[1]] },
        { key: 'A' + SEP + '__empty', kind: 'row', labels: ['Bank A', '(empty)'], miss: true, cells: [[2]] },
        { key: 'A' + SEP + '__sub', kind: 'sub', labels: ['Total: Bank A', ''], miss: false, cells: [[2]] },
      ],
      cols: [{ key: '__total', label: '', labels: [], sub: false }],
    });
    const spec = aSpec({
      rows: [
        { t: 'level', dim: '2' },
        { t: 'level', dim: '3' },
      ],
      cols: [],
    });

    const rows = arrangeRows(table, spec);
    expect(rows.map((row) => row.kind + ':' + row.miss)).toEqual([
      'grand:false',
      'group:true',
      'nested:true',
      'group:false',
      'nested:true',
    ]);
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
