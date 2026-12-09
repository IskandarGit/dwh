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
  emptyModeOf,
  fieldNameOf,
  hideOthers,
  isLink,
  lettersText,
  ratioText,
  roleNameOf,
  spareByChoices,
  spareByPart,
  spareOf,
  targetOf,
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

  it('names the field of reports a link is: the name a person gave, else the name its book goes by', () => {
    const named = view([column('A', 'ref:7'), column('B', 'ref:7:3'), column('C', 'text')], {
      books: [
        {
          id: 7,
          name: 'TEST',
          mainRole: 'TEST',
          rolesOn: true,
          roles: [{ id: 3, name: 'TEST 2' }],
          family: [7],
          kinds: [],
        },
      ],
    });
    expect(fieldNameOf(named, named.columns[0])).toBe('TEST');
    expect(fieldNameOf(named, named.columns[1])).toBe('TEST 2');
    expect(fieldNameOf(named, named.columns[2])).toBe('');
    // The line of a column says the name only when it is not the name of the book.
    expect(roleNameOf(named, named.columns[0])).toBe('');
    expect(roleNameOf(named, named.columns[1])).toBe('TEST 2');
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

  it('offers as a spare column every loaded column but the column itself, with no look at what it holds', () => {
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
    expect(backupChoices(sheet, key).map((other) => other.letters)).toEqual(['B', 'C', 'D', 'G']);
  });

  it('reads what becomes of an empty cell: the choice of a person, else the older settings of the column', () => {
    expect(emptyModeOf(column('A', 'ref:7', { empty: 'load', req: false }))).toBe('load');
    expect(emptyModeOf(column('A', 'ref:7', { empty: 'skip', req: true }))).toBe('skip');
    expect(emptyModeOf(column('A', 'ref:7', { empty: 'spare', fb: '' }))).toBe('spare');
    // Kept before the choice of three was there.
    expect(emptyModeOf(column('A', 'ref:7', { empty: null, req: true }))).toBe('skip');
    expect(emptyModeOf(column('A', 'ref:7', { empty: null, req: null }))).toBe('skip');
    expect(emptyModeOf(column('A', 'ref:7', { empty: null, req: false }))).toBe('load');
    expect(emptyModeOf(column('A', 'ref:7', { empty: null, req: true, fb: 'B' }))).toBe('spare');
    // A spare column counts only while the third choice stands.
    expect(spareOf(column('A', 'ref:7', { empty: 'spare', fb: 'B' }))).toBe('B');
    expect(spareOf(column('A', 'ref:7', { empty: 'load', fb: 'B' }))).toBe('');
    expect(spareOf(column('A', 'ref:7', { empty: null, req: true, fb: 'B' }))).toBe('B');
  });

  it('offers to look a spare value for by the code, each other code, the name or any of them', () => {
    const plain = { id: 7, name: 'TEST', mainRole: 'TEST', rolesOn: true, roles: [], family: [7], kinds: [] };
    const coded = { ...plain, kinds: [{ key: 'm', name: 'TEST code' }] };

    expect(spareByChoices(plain)).toEqual(['code', 'name', 'any']);
    expect(spareByChoices(coded)).toEqual(['code', 'kind:m', 'name', 'any']);
    expect(spareByPart(plain, 'code')).toEqual({ key: 'sbp.cols.spare_by.code' });
    expect(spareByPart(coded, 'code')).toEqual({ key: 'sbp.cols.spare_by.code_own' });
    expect(spareByPart(coded, 'kind:m')).toEqual({ key: 'sbp.cols.spare_by.kind', args: { name: 'TEST code' } });
    expect(spareByPart(coded, 'name')).toEqual({ key: 'sbp.cols.spare_by.name' });
    expect(spareByPart(coded, 'any')).toEqual({ key: 'sbp.cols.spare_by.any' });
  });

  it('builds the changes of the marked columns', () => {
    const columns = [column('A', 'text'), column('B', 'num'), column('C', 'text', { hidden: true })];
    expect(hideOthers(columns, new Set(['A']))).toEqual([{ letters: 'B', hidden: true }]);
    expect(applyToMarked(columns, new Set(['A', 'C']), 'date')).toEqual([
      { letters: 'A', hidden: false, role: 'date' },
      { letters: 'C', hidden: false, role: 'date' },
    ]);
  });

  it('lets a person go on when something is loaded: two columns of one book under one name are one field', () => {
    expect(columnsReady(null)).toBe(false);
    expect(columnsReady(view([column('A', 'num')]))).toBe(true);
    expect(columnsReady(view([column('A', 'num', { hidden: true }), column('B', 'calc')]))).toBe(false);
    expect(columnsReady(view([column('A', 'ref:7'), column('B', 'ref:7')]))).toBe(true);
  });
});
