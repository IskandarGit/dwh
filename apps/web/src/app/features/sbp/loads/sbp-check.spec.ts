import { describe, expect, it } from 'vitest';
import { SbpCheckLink, SbpCheckView, SbpLoad } from '../sbp-loads.api';
import { canLoad, checkLines, totalParts, totalState } from './sbp-check';
import { canOpenStep } from './sbp-upload';

const number = (value: number): string => String(value);

const link = (patch: Partial<SbpCheckLink>): SbpCheckLink => ({
  col: 'B',
  name: 'Филиал',
  by: 'code',
  kindName: null,
  bookId: 7,
  bookName: 'TEST филиал',
  found: 5,
  byName: 0,
  empty: 0,
  missingCount: 1,
  missingRows: 2,
  noneFound: false,
  missing: [{ code: '394', rows: 2, lostZero: true }],
  ...patch,
});

const view = (patch: Partial<SbpCheckView>): SbpCheckView => ({
  loadId: 1,
  revision: 1,
  status: 'draft',
  fileName: 'TEST.xlsx',
  sheet: 'TEST',
  blocked: null,
  read: 10,
  loaded: 8,
  rejectedCount: 2,
  rejected: [],
  links: [],
  problems: [],
  totals: [],
  calc: [],
  cuts: [],
  cut: 0,
  otherCutRows: 0,
  totalCheck: null,
  period: { options: [{ source: 'load', name: null }], selected: 'load', byDefault: 'load' },
  conflicts: [],
  columnNames: { B: 'Филиал', C: 'Сумма' },
  ...patch,
});

describe('checkLines', () => {
  it('lists a missing code with the button "add to the book" and the note about the lost zero', () => {
    const lines = checkLines(view({ links: [link({})] }), true, number);

    expect(lines).toHaveLength(2);
    expect(lines[0].what[0].key).toBe('sbp.check.what.missing_pre');
    expect(lines[0].action).toEqual({ kind: 'column', letters: 'B' });
    expect(lines[1].what.map((part) => part.key)).toEqual(['sbp.check.what.no_code', 'sbp.check.what.lost_zero']);
    expect(lines[1].action).toEqual({ kind: 'add', code: '394', bookId: 7 });
    expect(lines[1].rows).toBe(2);
  });

  it('offers no column actions once the rows are loaded, and no "add" for a link by name', () => {
    const lines = checkLines(view({ status: 'loaded', links: [link({ by: 'name' })] }), false, number);

    expect(lines[0].what[0].key).toBe('sbp.check.what.missing_post');
    expect(lines[0].action).toBeNull();
    expect(lines[1].what[0].key).toBe('sbp.check.what.no_name');
    expect(lines[1].action).toBeNull();
  });

  it('puts the column that loses the most rows first and folds the values not listed into one line', () => {
    const small = link({ col: 'B', missingRows: 2 });
    const big = link({
      col: 'D',
      name: 'Район',
      missingCount: 3,
      missingRows: 9,
      missing: [{ code: '1', rows: 4, lostZero: false }],
    });

    const lines = checkLines(view({ links: [small, big] }), true, number);

    expect(lines[0].col).toBe('D · Район');
    expect(lines[2].what[0]).toEqual({ key: 'sbp.check.what.more_values', args: { n: 2 } });
    expect(lines[2].rows).toBe(5);
    expect(lines[3].col).toBe('B · Филиал');
  });

  it('says of a column with nothing found that it is hardly a link, with the first codes', () => {
    const none = link({ found: 0, noneFound: true, missingCount: 25, missingRows: 25 });

    const lines = checkLines(view({ links: [none] }), true, number);

    expect(lines).toHaveLength(1);
    expect(lines[0].what[0].key).toBe('sbp.check.what.none_found');
    expect(lines[0].what[0].args?.['codes']).toBe('394 …');
  });

  it('lists empty codes, totals, calculated columns, other cuts and a total that differs', () => {
    const lines = checkLines(
      view({
        problems: [{ why: 'empty_key', col: 'B', name: 'Филиал', fb: 'D', rows: 12, rowNos: [5, 6] }],
        totals: [
          { rowNo: 20, why: { kind: 'word', word: 'жами', from: 0, to: 0, nested: false } },
          { rowNo: 21, why: { kind: 'above', word: '', from: 5, to: 19, nested: false } },
        ],
        calc: [{ letters: 'F', name: 'Доля', formula: null }],
        cuts: [
          { firstRow: 5, lastRow: 19, title: [] },
          { firstRow: 25, lastRow: 30, title: [] },
        ],
        cut: 1,
        otherCutRows: 6,
        totalCheck: {
          rowNo: 20,
          bad: 1,
          cols: [{ col: 'C', file: 100, sum: 90, loaded: 80, rejected: 10, ok: false }],
        },
      }),
      true,
      number,
    );

    expect(lines.map((line) => line.what[0].key)).toEqual([
      'sbp.check.what.empty_key_spare',
      'sbp.check.what.totals_by_sum',
      'sbp.check.what.calc',
      'sbp.check.what.cut',
      'sbp.check.what.total_differs',
    ]);
    expect(lines[0].note).toEqual({ key: 'sbp.check.action.rows_more', args: { rows: '5, 6', n: 12 } });
    expect(lines[3].rows).toBe(6);
    expect(lines[4].col).toBe('C · Сумма');
    expect(lines[4].what[0].args).toEqual({ file: '100', sum: '90', diff: '-10' });
  });
});

describe('totalState', () => {
  it('tells apart no total, a total with no numbers, a total that differs and one that agrees', () => {
    const col = { col: 'C', file: 1, sum: 1, loaded: 1, rejected: 0, ok: true };

    expect(totalState(view({}))).toBe('none');
    expect(totalState(view({ totalCheck: { rowNo: 9, bad: 0, cols: [] } }))).toBe('no_numbers');
    expect(totalState(view({ totalCheck: { rowNo: 9, bad: 1, cols: [{ ...col, ok: false }] } }))).toBe('bad');
    expect(totalState(view({ totalCheck: { rowNo: 9, bad: 0, cols: [col] } }))).toBe('ok');
  });
});

describe('canLoad', () => {
  it('lets a draft be loaded unless there is nothing to load or two links are not told apart', () => {
    expect(canLoad(view({}))).toBe(true);
    expect(canLoad(view({ blocked: 'all_hidden' }))).toBe(false);
    expect(canLoad(view({ conflicts: [{ books: [7], letters: ['B', 'D'] }] }))).toBe(false);
    expect(canLoad(view({ status: 'loaded' }))).toBe(false);
    expect(canLoad(null)).toBe(false);
  });
});

describe('canOpenStep', () => {
  const load = (patch: Partial<SbpLoad>): SbpLoad => ({
    id: 1,
    revision: 1,
    status: 'draft',
    fileName: 'TEST.xlsx',
    fileSize: 1,
    sheets: ['TEST'],
    sheet: 'TEST',
    sheetView: null,
    ...patch,
  });

  it('keeps only the check open once the rows are loaded', () => {
    const loaded = load({ status: 'loaded' });

    expect([1, 2, 3, 4].map((step) => canOpenStep(loaded, step))).toEqual([false, false, false, true]);
  });

  it('opens the columns and the check of a draft only with a header that is set', () => {
    const header = { firstCell: 'A1', firstRow: 1, lastRow: 1, firstColumn: 0 };
    const sheetView = {
      header,
      guess: header,
      lastRow: 5,
      dataRows: 4,
      grid: { letters: [], rows: [], moreRows: 0, moreColumns: 0 },
      columns: [],
    };

    expect([1, 2, 3, 4].map((step) => canOpenStep(load({}), step))).toEqual([true, false, false, false]);
    expect([1, 2, 3, 4].map((step) => canOpenStep(load({ sheetView }), step))).toEqual([true, true, true, true]);
    expect(canOpenStep(null, 1)).toBe(true);
  });

  it('says of the total of the file that it fits, differs or has no numbers, and nothing when there is none', () => {
    const col = { col: 'B', file: 10, sum: 10, loaded: 10, rejected: 0, ok: true };

    expect(totalParts(view({ totalCheck: null }))).toEqual([]);
    expect(totalParts(view({ totalCheck: { rowNo: 3, cols: [], bad: 0 } }))).toEqual([
      { key: 'sbp.check.sum.total_no_numbers' },
    ]);
    expect(totalParts(view({ totalCheck: { rowNo: 3, cols: [col, col], bad: 1 } }))).toEqual([
      { key: 'sbp.check.sum.total_bad', args: { bad: 1, total: 2 } },
    ]);
    expect(totalParts(view({ rejectedCount: 0, totalCheck: { rowNo: 3, cols: [col], bad: 0 } }))).toEqual([
      { key: 'sbp.check.summary.total_ok', args: { total: 1 } },
    ]);
    expect(totalParts(view({ rejectedCount: 2, totalCheck: { rowNo: 3, cols: [col], bad: 0 } }))).toEqual([
      { key: 'sbp.check.summary.total_ok', args: { total: 1 } },
      { key: 'sbp.check.summary.total_with_rejected' },
    ]);
  });
});
