import { describe, expect, it } from 'vitest';
import { SbpBookOption } from '../sbp-loads.api';
import { aColumnsView, aLoadColumn } from '../sbp-testing';
import { byPart, inConflict, roleNameOf, settingParts, whatIcon } from './sbp-columns';

const book = (patch: Partial<SbpBookOption> = {}): SbpBookOption => ({
  id: 1,
  name: 'District',
  mainRole: 'TEST office',
  rolesOn: true,
  roles: [{ id: 5, name: 'TEST borrower' }],
  family: [1],
  kinds: [{ key: '33', name: 'TEST code 4' }],
  ...patch,
});

describe('the line of a column on the step "what every column holds"', () => {
  it('puts a symbol of its own before every kind of column', () => {
    expect(whatIcon(aLoadColumn('A', 'ref:1'))).toBe('link');
    expect(whatIcon(aLoadColumn('A', 'num'))).toBe('tag');
    expect(whatIcon(aLoadColumn('A', 'date'))).toBe('calendar_today');
    expect(whatIcon(aLoadColumn('A', 'id'))).toBe('pin');
    expect(whatIcon(aLoadColumn('A', 'text'))).toBe('notes');
    expect(whatIcon(aLoadColumn('A', 'calc'))).toBe('functions');
    expect(whatIcon(aLoadColumn('A', 'ref:1', { hidden: true }))).toBe('visibility_off');
  });

  it('names the field of a link in its line when a person gave it a name of its own', () => {
    const view = aColumnsView({ books: [book()] });

    expect(roleNameOf(view, aLoadColumn('A', 'ref:1'))).toBe('TEST office');
    expect(roleNameOf(view, aLoadColumn('A', 'ref:1:5'))).toBe('TEST borrower');
    expect(roleNameOf(aColumnsView({ books: [book({ mainRole: book().name })] }), aLoadColumn('A', 'ref:1'))).toBe('');
    expect(roleNameOf(view, aLoadColumn('A', 'num'))).toBe('');
  });

  it('says how the values of a link are looked for: by name, by a kind of code, by the own code', () => {
    const view = aColumnsView({ books: [book(), book({ id: 2, kinds: [] })] });

    expect(byPart(view, aLoadColumn('A', 'ref:1', { by: 'name' }))).toEqual({ key: 'sbp.cols.by.name' });
    expect(byPart(view, aLoadColumn('A', 'ref:1', { kind: '33' }))).toEqual({
      key: 'sbp.cols.by.kind',
      args: { name: 'TEST code 4' },
    });
    expect(byPart(view, aLoadColumn('A', 'ref:1'))).toEqual({ key: 'sbp.cols.by.code_own' });
    expect(byPart(view, aLoadColumn('A', 'ref:2'))).toEqual({ key: 'sbp.cols.by.code' });
  });

  it('names in the line of a link the way it is looked for and what becomes of its empty cells', () => {
    const view = aColumnsView({ books: [book()] });
    const by = { key: 'sbp.cols.by.kind', args: { name: 'TEST code 4' } };

    // "Load the row" is the usual: the line says nothing of it. The name of the field has a column of its own.
    expect(settingParts(view, aLoadColumn('A', 'ref:1:5', { kind: '33' }))).toEqual([by]);
    expect(settingParts(view, aLoadColumn('A', 'ref:1:5', { kind: '33', empty: 'skip' }))).toEqual([
      by,
      { key: 'sbp.cols.detail.skip_empty' },
    ]);
    expect(settingParts(view, aLoadColumn('A', 'ref:1:5', { kind: '33', empty: 'spare', fb: 'D' }))).toEqual([
      by,
      { key: 'sbp.cols.detail.backup', args: { col: 'D' } },
    ]);
    // The third choice with no column named yet takes nothing from anywhere.
    expect(settingParts(view, aLoadColumn('A', 'ref:1:5', { kind: '33', empty: 'spare' }))).toEqual([by]);
    // A column kept before the choice was there: required and with a spare column is the third choice.
    expect(settingParts(view, aLoadColumn('A', 'ref:1:5', { kind: '33', empty: null, req: true, fb: 'D' }))).toEqual([
      by,
      { key: 'sbp.cols.detail.backup', args: { col: 'D' } },
    ]);
    expect(settingParts(view, aLoadColumn('A', 'ref:1:5', { kind: '33', empty: null, req: true }))).toEqual([
      by,
      { key: 'sbp.cols.detail.skip_empty' },
    ]);
  });

  it('says nothing of a plain column, and names a unit other than "as in the file"', () => {
    const view = aColumnsView();

    expect(settingParts(view, aLoadColumn('B', 'num'))).toEqual([]);
    expect(settingParts(view, aLoadColumn('B', 'text'))).toEqual([]);
    expect(settingParts(view, aLoadColumn('B', 'text', { inReports: true }))).toEqual([
      { key: 'sbp.cols.detail.in_reports' },
    ]);
    expect(settingParts(view, aLoadColumn('B', 'num', { unit: 1000 }))).toEqual([{ key: 'sbp.cols.unit.thousands' }]);
    expect(settingParts(view, aLoadColumn('B', 'num', { unit: 1000000 }))).toEqual([{ key: 'sbp.cols.unit.millions' }]);
  });

  it('says what the file works a column out of, loaded or not, and that the header gave no name', () => {
    const view = aColumnsView();
    const sum = { kind: 'sum' as const, cols: ['F', 'J', 'N'], a: null, b: null, pct: false, ok: 9, rows: 10 };
    const ratio = { kind: 'ratio' as const, cols: [], a: 'C', b: 'D', pct: true, ok: 10, rows: 10 };
    const junk = { code: 'no_name' as const, args: {} };

    expect(settingParts(view, aLoadColumn('E', 'num', { hidden: true, formula: sum }))).toEqual([
      { key: 'sbp.cols.detail.sum', args: { cols: 'F, J, N' } },
    ]);
    expect(settingParts(view, aLoadColumn('E', 'num', { hidden: true, formula: ratio }))).toEqual([
      { key: 'sbp.cols.detail.ratio', args: { formula: 'C / D × 100' } },
    ]);
    expect(settingParts(view, aLoadColumn('E', 'calc', { formula: sum }))).toEqual([
      { key: 'sbp.cols.detail.formula_fit', args: { ok: 9, rows: 10 } },
    ]);
    expect(settingParts(view, aLoadColumn('E', 'text', { hidden: true, junk }))).toEqual([
      { key: 'sbp.cols.note.no_name' },
    ]);
  });

  it('knows the columns that point at one book in one role', () => {
    const view = aColumnsView({ conflicts: [{ books: [1], letters: ['A', 'C'] }] });

    expect(inConflict(view, aLoadColumn('A', 'ref:1'))).toBe(true);
    expect(inConflict(view, aLoadColumn('B', 'num'))).toBe(false);
  });
});

describe('a first value of a column', () => {
  it('shows a long fraction as a number is read and leaves codes, names and short numbers as they are', async () => {
    const { exampleText } = await import('./sbp-columns');

    expect(exampleText('1234567.8912345678', 'ru')).toMatch(/^1\s234\s567,89$/);
    expect(exampleText('-0.125', 'ru')).toBe('-0,13');
    for (const value of ['2611', '0012', '26.5', '12.25', 'TEST name', ''])
      expect(exampleText(value, 'ru')).toBe(value);
  });
});
