import { describe, expect, it } from 'vitest';
import { SbpCheckLink, SbpCheckView, SbpLoad } from '../sbp-loads.api';
import { SbpOutPart, canLoad, checkLines, outcomeLines, skippedRows, totalState } from './sbp-check';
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
  it('lists a missing code under the line of its column, with the button "add to the book" and the lost zero', () => {
    const lines = checkLines(view({ links: [link({})] }), true, number);

    expect(lines).toHaveLength(2);
    expect(lines[0].what[0]).toEqual({ key: 'sbp.check.err.missing', args: { n: 1, book: 'TEST филиал' } });
    expect(lines[0].where).toBe('B · Филиал');
    expect(lines[0].action).toEqual({ kind: 'column', letters: 'B' });
    expect(lines[0].child).toBe(false);
    expect(lines[1].what.map((part) => part.key)).toEqual(['sbp.check.err.code', 'sbp.check.what.lost_zero']);
    expect(lines[1].action).toEqual({ kind: 'add', code: '394', bookId: 7 });
    expect(lines[1].rows).toBe(2);
    expect(lines[1].child).toBe(true);
    expect(lines[1].where).toBe('');
  });

  it('says of a value of the spare column which column it stands in, and offers no "add" for it', () => {
    const missing = [
      { code: 'TEST name', rows: 1, lostZero: false, via: 'F' },
      { code: '394', rows: 1, lostZero: false, via: null },
    ];
    const lines = checkLines(view({ links: [link({ missingCount: 2, missing })] }), true, number);

    expect(lines[1].what).toEqual([{ key: 'sbp.check.err.spare_value', args: { code: 'TEST name', col: 'F' } }]);
    expect(lines[1].action).toBeNull();
    expect(lines[2].what).toEqual([{ key: 'sbp.check.err.code', args: { code: '394' } }]);
    expect(lines[2].action).toEqual({ kind: 'add', code: '394', bookId: 7 });
  });

  it('leads from the rows with an empty code to the panel of their column, until the rows are loaded', () => {
    const problems: SbpCheckView['problems'] = [
      { why: 'empty_key', col: 'B', name: 'Филиал', fb: '', rows: 3, rowNos: [5, 8, 11] },
      { why: 'not_number', col: 'C', name: 'Сумма', fb: '', rows: 1, rowNos: [6] },
    ];

    expect(checkLines(view({ problems }), true, number).map((line) => line.action)).toEqual([
      { kind: 'column', letters: 'B' },
      null,
    ]);
    expect(checkLines(view({ problems }), false, number).map((line) => line.action)).toEqual([null, null]);
  });

  it('offers no column actions once the rows are loaded, and no "add" for a link by name', () => {
    const lines = checkLines(view({ status: 'loaded', links: [link({ by: 'name' })] }), false, number);

    expect(lines[0].what[0].key).toBe('sbp.check.err.missing');
    expect(lines[0].action).toBeNull();
    expect(lines[1].what[0].key).toBe('sbp.check.err.name');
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

    expect(lines[0].where).toBe('D · Район');
    expect(lines[2].what[0]).toEqual({ key: 'sbp.check.what.more_values', args: { n: 2 } });
    expect(lines[2].rows).toBe(5);
    expect(lines[2].child).toBe(true);
    expect(lines[3].where).toBe('B · Филиал');
  });

  it('says of a column with nothing found that it is hardly a link, with the first codes', () => {
    const none = link({ found: 0, noneFound: true, missingCount: 25, missingRows: 25 });

    const lines = checkLines(view({ links: [none] }), true, number);

    expect(lines).toHaveLength(1);
    expect(lines[0].what[0].key).toBe('sbp.check.what.none_found');
    expect(lines[0].what[0].args?.['codes']).toBe('394 …');
    expect(lines[0].action).toEqual({ kind: 'column', letters: 'B' });
  });

  it('lists the rows with an empty code and a total that differs, and nothing that is left out with no fault', () => {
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
      'sbp.check.err.total_differs',
    ]);
    expect(lines[0].where).toBe('B · Филиал');
    expect(lines[0].note).toEqual({ key: 'sbp.check.action.rows_more', args: { rows: '5, 6', n: 12 } });
    expect(lines[1].where).toBe('C · Сумма');
    expect(lines[1].rows).toBeNull();
    expect(lines[1].what[0].args).toEqual({ file: '100', sum: '90', diff: '−10' });
  });

  it('writes a sum above the total of the file with a plus', () => {
    const totalCheck = {
      rowNo: 20,
      bad: 1,
      cols: [{ col: 'C', file: 980, sum: 1010, loaded: 1010, rejected: 0, ok: false }],
    };

    expect(checkLines(view({ totalCheck }), true, number)[0].what[0].args?.['diff']).toBe('+30');
  });
});

describe('outcomeLines', () => {
  const keys = (parts: SbpOutPart[]): string[] =>
    parts.map((part) => (typeof part.text === 'string' ? part.text : part.text.key));
  const col = { col: 'C', file: 1, sum: 1, loaded: 1, rejected: 0, ok: true };
  const cuts = [
    { firstRow: 10, lastRow: 21, title: [] },
    { firstRow: 23, lastRow: 41, title: [] },
  ];
  const word = { rowNo: 9, why: { kind: 'word' as const, word: 'ЖАМИ', from: 0, to: 0, nested: false } };
  // The sheet of the sketch: 32 rows read, 12 loaded, the total in row 9 and the second cut of 19 rows.
  const sheet = {
    read: 32,
    loaded: 12,
    rejectedCount: 0,
    totals: [word],
    cuts,
    cut: 1,
    otherCutRows: 19,
    totalCheck: { rowNo: 9, bad: 0, cols: [col, col] },
  };

  it('says of a clean sheet what is loaded and what is left out with no fault, and the numbers make what is read', () => {
    const lines = outcomeLines(view(sheet), true, number);

    expect(lines.map((line) => line.kind)).toEqual(['load', 'skipped']);
    expect(lines[0].lead).toEqual({ key: 'sbp.check.out.will_load', args: { count: 12 } });
    expect(lines[0].tone).toBe('ok');
    expect(keys(lines[0].parts)).toEqual(['· ', 'sbp.check.out.no_errors']);
    expect(lines[1].lead).toEqual({ key: 'sbp.check.out.skipping', args: { count: 20 } });
    expect(keys(lines[1].parts)).toEqual([
      'sbp.check.out.not_error',
      ' ',
      'sbp.check.out.total_word',
      ', ',
      'sbp.check.out.fits',
      ' · ',
      'sbp.check.out.cut',
      ' ',
      'sbp.check.out.cut_rows',
    ]);
    expect(lines[1].parts[2].text).toEqual({ key: 'sbp.check.out.total_word', args: { word: 'ЖАМИ', row: 9 } });
    expect(lines[1].parts[4].tip).toEqual({ key: 'sbp.check.out.fits_hint', args: { total: 2 } });
    expect(lines[1].parts[6]).toEqual({
      text: { key: 'sbp.check.out.cut', args: { n: 2 } },
      tip: { key: 'sbp.check.out.cut_hint', args: { n: 2, cut: 1 } },
      id: 'cut',
    });
    expect(lines[1].parts[8].text).toEqual({ key: 'sbp.check.out.cut_rows', args: { from: 23, to: 41 } });
    expect(skippedRows(view(sheet))).toBe(20);
  });

  it('says of the loaded rows which fields have no value in how many of them, and how many took a spare value', () => {
    const lines = outcomeLines(
      view({
        loaded: 11,
        rejectedCount: 1,
        emptyFields: [
          { name: 'TEST mahalla', rows: 2 },
          { name: 'TEST district', rows: 1 },
        ],
        spareRows: 1,
      }),
      true,
      number,
    );

    expect(lines.map((line) => line.kind)).toEqual(['load', 'empty', 'empty', 'spare', 'rejected']);
    expect(lines.map((line) => line.id)).toEqual([undefined, 'empty-0', 'empty-1', undefined, undefined]);
    expect(lines[1].lead).toEqual({ key: 'sbp.check.out.empty_field', args: { count: 2, name: 'TEST mahalla' } });
    expect(keys(lines[1].parts)).toEqual(['sbp.check.out.empty_field_rest']);
    expect(lines[1].tone).toBe('info');
    expect(lines[3].lead).toEqual({ key: 'sbp.check.out.via_spare', args: { count: 1 } });
    // A sheet with none of the two says nothing of them, and an older answer that has no such counts neither.
    expect(outcomeLines(view({ emptyFields: [], spareRows: 0 }), true, number).map((line) => line.kind)).toEqual([
      'load',
      'rejected',
    ]);
    expect(outcomeLines(view({}), true, number).map((line) => line.kind)).toEqual(['load', 'rejected']);
  });

  it('sets the sum of a number column of the file against the sum of the rows that are loaded', () => {
    const sums = [{ col: 'D', name: 'TEST sum', sum: 1200, loaded: 990 }];
    const lost = outcomeLines(view({ loaded: 9, rejectedCount: 3, sums }), true, number);

    expect(lost.map((line) => line.kind)).toEqual(['load', 'rejected', 'sum']);
    expect(lost[2].lead).toEqual({
      key: 'sbp.check.out.sum_will',
      args: { name: 'TEST sum', file: '1200', loaded: '990' },
    });
    expect(lost[2].parts).toEqual([{ text: { key: 'sbp.check.out.sum_short', args: { diff: '210' } } }]);
    expect(lost[2].tone).toBe('bad');

    const whole = outcomeLines(view({ sums: [{ ...sums[0], loaded: 1200.001 }] }), false, number);
    expect(whole[2].lead.key).toBe('sbp.check.out.sum_done');
    expect(whole[2].parts).toEqual([{ text: { key: 'sbp.check.out.sum_fits' } }]);
    expect(whole[2].tone).toBe('ok');
  });

  it('names only the columns that lose something when the sheet has many number columns', () => {
    const column = (col: string, loaded: number) => ({ col, name: 'TEST ' + col, sum: 100, loaded });
    const many = ['C', 'D', 'E', 'F', 'G', 'H'];

    const whole = outcomeLines(view({ sums: many.map((col) => column(col, 100)) }), true, number);
    expect(whole.filter((line) => line.kind === 'sum').map((line) => line.lead)).toEqual([
      { key: 'sbp.check.out.sums_fit', args: { n: 6 } },
    ]);

    const lost = outcomeLines(view({ sums: many.map((col, at) => column(col, at ? 90 : 100)) }), true, number);
    expect(lost.filter((line) => line.kind === 'sum').map((line) => line.id)).toEqual([
      'sum-D',
      'sum-E',
      'sum-F',
      'sum-more',
    ]);
    expect(lost.find((line) => line.id === 'sum-more')?.lead).toEqual({
      key: 'sbp.check.out.sums_more',
      args: { n: 2 },
    });
  });

  it('adds a line of the rows that are not loaded and says the total fits together with them', () => {
    const lines = outcomeLines(view({ ...sheet, loaded: 7, rejectedCount: 5 }), true, number);

    expect(lines.map((line) => line.kind)).toEqual(['load', 'rejected', 'skipped']);
    expect(lines[0].parts).toEqual([]);
    expect(lines[1].lead).toEqual({ key: 'sbp.check.out.will_not', args: { count: 5 } });
    expect(keys(lines[1].parts)).toEqual(['sbp.check.out.errors_above']);
    expect(keys(lines[2].parts)).toContain('sbp.check.out.fits_with_rejected');
    const counts = lines.map((line) => Number(line.lead.args?.['count']));
    expect(counts.reduce((sum, count) => sum + count, 0)).toBe(32);
  });

  it('says in red that the total differs, and then nothing of the total fitting', () => {
    const totalCheck = { rowNo: 9, bad: 2, cols: [col, { ...col, ok: false }, { ...col, ok: false }] };

    const lines = outcomeLines(view({ ...sheet, totalCheck }), true, number);

    expect(lines.map((line) => line.kind)).toEqual(['load', 'total', 'skipped']);
    expect(lines[0].parts).toEqual([]);
    expect(lines[1].tone).toBe('bad');
    expect(lines[1].lead).toEqual({ key: 'sbp.check.out.total_bad' });
    expect(lines[1].parts[0].text).toEqual({ key: 'sbp.check.out.total_bad_in', args: { count: 2, total: '3' } });
    expect(keys(lines[2].parts)).not.toContain('sbp.check.out.fits');
  });

  it('speaks of the rows as loaded once they are, with the date after the first line', () => {
    const loaded = view({ ...sheet, status: 'loaded', loaded: 7, rejectedCount: 5 });

    const lines = outcomeLines(loaded, false, number, '19.11.2026 12:39');

    expect(lines.map((line) => line.lead.key)).toEqual([
      'sbp.check.out.loaded',
      'sbp.check.out.not_loaded',
      'sbp.check.out.skipped',
    ]);
    expect(lines[0].parts).toEqual([{ text: '· ' }, { text: '19.11.2026 12:39', id: 'loaded-at' }]);
  });

  it('says that not one row is loaded, names several totals by their rows and a total with no numbers', () => {
    const above = { rowNo: 21, why: { kind: 'above' as const, word: '', from: 5, to: 19, nested: false } };
    const lines = outcomeLines(
      view({
        read: 2,
        loaded: 0,
        rejectedCount: 0,
        totals: [word, above],
        totalCheck: { rowNo: 9, bad: 0, cols: [] },
        cuts: [cuts[0], { firstRow: 0, lastRow: 0, title: [] }],
        cut: 1,
      }),
      true,
      number,
    );

    expect(lines[0].lead).toEqual({ key: 'sbp.check.out.none_will' });
    expect(lines[0].tone).toBe('warn');
    expect(keys(lines[1].parts)).toEqual([
      'sbp.check.out.not_error',
      ' ',
      'sbp.check.out.totals',
      ', ',
      'sbp.check.out.no_numbers',
      ' · ',
      'sbp.check.out.totals_by_sum',
      ' · ',
      'sbp.check.out.cut',
      ' ',
      'sbp.check.out.cut_empty',
    ]);
    expect(lines[1].parts[2].text).toEqual({ key: 'sbp.check.out.totals', args: { rows: '9, 21' } });
    expect(lines[1].parts[6].text).toEqual({ key: 'sbp.check.out.totals_by_sum', args: { n: 1 } });
  });

  it('names the columns the file works out itself in a line of their own: they are columns, not rows', () => {
    const calc = [
      { letters: 'F', name: 'Доля', formula: null },
      { letters: 'H', name: 'Остаток', formula: null },
    ];

    const lines = outcomeLines(view({ read: 8, rejectedCount: 0, calc }), true, number);

    expect(lines.map((line) => line.kind)).toEqual(['load', 'calc']);
    expect(lines[1].lead).toEqual({ key: 'sbp.check.out.calc', args: { count: 2 } });
    expect(lines[1].parts).toEqual([{ text: 'F · Доля, H · Остаток' }]);
  });

  it('names many totals by the first rows and the count of all', () => {
    const totals = Array.from({ length: 12 }, (_, index) => ({ ...word, rowNo: index + 1 }));

    const lines = outcomeLines(view({ read: 20, loaded: 8, rejectedCount: 0, totals }), true, number);

    expect(lines[1].parts[2].text).toEqual({
      key: 'sbp.check.out.totals_more',
      args: { rows: '1, 2, 3, 4, 5, 6, 7, 8, 9, 10', n: 12 },
    });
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
});
