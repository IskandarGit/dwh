import { describe, expect, it } from 'vitest';
import { SbpColumnsView, SbpLoadColumn } from '../sbp-loads.api';
import {
  SBP_SKIP,
  applyToMarked,
  backupChoices,
  bookOf,
  choiceChange,
  choiceOf,
  columnsReady,
  countColumns,
  hideOthers,
  isLink,
  lettersText,
  ratioText,
  targetOf,
  withBookRole,
} from './sbp-columns';

const column = (letters: string, role: string, more: Partial<SbpLoadColumn> = {}): SbpLoadColumn => ({
  index: letters.charCodeAt(0) - 65,
  letters,
  fileName: `TEST ${letters}`,
  name: `TEST ${letters}`,
  examples: [],
  role,
  hidden: false,
  formula: null,
  note: null,
  formulaSheets: [],
  by: null,
  req: null,
  unit: 1,
  fb: '',
  fbAuto: false,
  sibling: null,
  junk: null,
  kind: null,
  measure: null,
  ...more,
});

const view = (columns: SbpLoadColumn[], more: Partial<SbpColumnsView> = {}): SbpColumnsView => ({
  loadId: 1,
  revision: 1,
  changed: false,
  columns,
  dataRows: 3,
  totals: [],
  cuts: [],
  cut: 0,
  empty: {},
  conflicts: [],
  books: [
    { id: 7, name: 'TEST', mainRole: '', rolesOn: true, roles: [{ id: 3, name: 'TEST 2' }], family: [7], kinds: [] },
  ],
  measures: [],
  measureOptions: [],
  ...more,
});

describe('sbp upload wizard, the columns', () => {
  it('reads the book and the role of a link', () => {
    expect(targetOf('ref:7')).toEqual({ bookId: 7, roleId: 0 });
    expect(targetOf('ref:7:3')).toEqual({ bookId: 7, roleId: 3 });
    expect(targetOf('num')).toBeNull();
    expect(isLink(column('A', 'ref:7'))).toBe(true);
    expect(isLink(column('A', 'ref:7', { hidden: true }))).toBe(false);
    expect(bookOf(view([]), column('A', 'ref:7:3'))?.name).toBe('TEST');
    expect(bookOf(view([]), column('A', 'ref:8'))).toBeNull();
  });

  it('shows a link by its book whatever its role, and a column that is not loaded as such', () => {
    expect(choiceOf(column('A', 'ref:7:3'))).toBe('ref:7');
    expect(choiceOf(column('A', 'num'))).toBe('num');
    expect(choiceOf(column('A', 'num', { hidden: true }))).toBe(SBP_SKIP);
  });

  it('turns a choice into a change: "not loaded" hides, anything else shows and sets the role', () => {
    expect(choiceChange('B', SBP_SKIP)).toEqual({ letters: 'B', hidden: true });
    expect(choiceChange('B', 'date')).toEqual({ letters: 'B', hidden: false, role: 'date' });
  });

  it('sets the role of the book of a link', () => {
    expect(withBookRole(column('A', 'ref:7'), '3')).toBe('ref:7:3');
    expect(withBookRole(column('A', 'ref:7:3'), '')).toBe('ref:7');
    expect(withBookRole(column('A', 'text'), '3')).toBe('text');
  });

  it('counts the columns by kind', () => {
    const counts = countColumns([
      column('A', 'ref:7'),
      column('B', 'num'),
      column('C', 'num'),
      column('D', 'date'),
      column('E', 'id'),
      column('F', 'calc'),
      column('G', 'text', { hidden: true }),
    ]);
    expect(counts).toEqual({ link: 1, num: 2, date: 1, text: 1, calc: 1, skip: 1 });
  });

  it('writes the columns of a sum in short', () => {
    expect(lettersText(['C', 'D', 'E', 'F'])).toEqual({ text: 'C…F', count: 4, short: true });
    expect(lettersText(['C', 'E'])).toEqual({ text: 'C, E', count: 2, short: false });
    expect(lettersText(['Z', 'AA', 'AB']).text).toBe('Z…AB');
    const far = ['A', 'C', 'E', 'G', 'I', 'K', 'M', 'O', 'Q', 'S', 'U', 'W', 'Y'];
    expect(lettersText(far).text).toBe('A, C, E, …, Y');
  });

  it('writes a ratio as a person reads it', () => {
    const formula = { kind: 'ratio' as const, cols: [], a: 'C', b: 'D', pct: false, ok: 5, rows: 5 };
    expect(ratioText(formula)).toBe('C / D');
    expect(ratioText({ ...formula, pct: true })).toBe('C / D × 100');
  });

  it('offers as a backup the loaded columns that are not numbers, dates or worked out', () => {
    const key = column('A', 'ref:7');
    const sheet = view([
      key,
      column('B', 'text'),
      column('C', 'num'),
      column('D', 'ref:7'),
      column('E', 'text', { hidden: true }),
      column('F', 'calc'),
      column('G', 'date'),
    ]);
    expect(backupChoices(sheet, key).map((other) => other.letters)).toEqual(['B', 'D']);
  });

  it('builds the changes of the marked columns', () => {
    const columns = [column('A', 'text'), column('B', 'num'), column('C', 'text', { hidden: true })];
    expect(hideOthers(columns, new Set(['A']))).toEqual([{ letters: 'B', hidden: true }]);
    expect(applyToMarked(columns, new Set(['A', 'C']), 'date')).toEqual([
      { letters: 'A', hidden: false, role: 'date' },
      { letters: 'C', hidden: false, role: 'date' },
    ]);
  });

  it('lets a person go on only when something is loaded and no two columns share a book with no role', () => {
    expect(columnsReady(null)).toBe(false);
    expect(columnsReady(view([column('A', 'num')]))).toBe(true);
    expect(columnsReady(view([column('A', 'num', { hidden: true }), column('B', 'calc')]))).toBe(false);
    const clash = view([column('A', 'ref:7'), column('B', 'ref:7')], {
      conflicts: [{ books: [7], letters: ['A', 'B'] }],
    });
    expect(columnsReady(clash)).toBe(false);
  });
});
