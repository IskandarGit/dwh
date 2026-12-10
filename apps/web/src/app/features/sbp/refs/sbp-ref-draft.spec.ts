import { describe, expect, it } from 'vitest';
import { ProblemDetail } from '@core/models/common.models';
import { SbpColumn, SbpRef, SbpRow } from '../sbp-refs.api';
import {
  cellText,
  emptyStructureDraft,
  newColumnDraft,
  partChoices,
  problemFields,
  problemLines,
  rowEditOf,
  rowRequest,
  structureDraftOf,
  structureRequest,
  withoutLostParts,
} from './sbp-ref-draft';

const WORDS = { yes: 'да', no: 'нет', missing: 'нет в справочнике', unnamed: 'без названия' };

const column = (patch: Partial<SbpColumn>): SbpColumn => ({
  id: 7,
  name: 'TEST column',
  type: 'text',
  textLen: 50,
  targetRefId: null,
  choices: [],
  required: false,
  hidden: false,
  hasData: false,
  parts: [],
  ...patch,
});

const row = (vals: SbpRow['vals'], labels: SbpRow['labels'] = {}): SbpRow => ({
  id: 1,
  revision: 2,
  code: '00014',
  name: 'TEST row',
  vals,
  labels,
});

const book: SbpRef = {
  id: 3,
  name: 'TEST book',
  descr: 'TEST',
  codeLen: 5,
  codePad: true,
  nameLen: 200,
  lockVersion: 4,
  archived: false,
  rowCount: 1,
  modifiedAt: '2026-11-12T10:00:00Z',
  columns: [
    column({ id: 7, name: 'TEST city', textLen: 50 }),
    column({ id: 8, name: 'TEST kind', type: 'choice', textLen: null, choices: ['a', 'b'], hasData: true }),
    column({ id: 9, name: 'TEST bank', type: 'ref', textLen: null, targetRefId: 2, hidden: true }),
  ],
  usedBy: [],
  rolesOn: false,
  roles: [{ id: 0, name: '', main: true }],
};

describe('structure draft', () => {
  it('starts a new book as the prototype does: code of 10 characters, name of 200, no own columns', () => {
    expect(emptyStructureDraft()).toEqual({
      name: '',
      descr: '',
      codeLen: '10',
      codePad: false,
      nameLen: '200',
      columns: [],
    });
    expect(newColumnDraft()).toMatchObject({ id: null, type: 'text', textLen: '100', required: false, hidden: false });
  });

  it('gives every new column a word of its own, so a composite column can list it as a part', () => {
    const first = newColumnDraft();
    const second = newColumnDraft([first]);
    expect([first.key, second.key, newColumnDraft([second]).key]).toEqual(['new-1', 'new-2', 'new-3']);
    expect(structureDraftOf(book).columns.map((c) => c.key)).toEqual(['7', '8', '9']);
  });

  it('sends a composite column with its parts and a new column with the word the parts know it by', () => {
    const link = { ...newColumnDraft(), name: 'TEST place', type: 'ref' as const, targetRefId: 2 };
    const composite = {
      ...newColumnDraft([link]),
      name: 'TEST full name',
      type: 'composite' as const,
      parts: [link.key, '7', 'name'],
    };
    const draft = { ...structureDraftOf(book), columns: [...structureDraftOf(book).columns, link, composite] };
    const sent = structureRequest(draft, book.lockVersion).columns;

    expect(sent[0]).not.toHaveProperty('key');
    expect(sent[0]).not.toHaveProperty('parts');
    expect(sent[3]).toMatchObject({ id: null, type: 'ref', key: 'new-1' });
    expect(sent[4]).toMatchObject({ id: null, type: 'composite', key: 'new-2', parts: ['new-1', '7', 'name'] });
  });

  it('offers the code, the name and the columns that hold a text as parts — no tick, no composite, no hidden one', () => {
    const draft = structureDraftOf({
      ...book,
      columns: [
        ...book.columns,
        column({ id: 10, name: 'TEST tick', type: 'bool' }),
        column({ id: 11, name: 'TEST built', type: 'composite', parts: ['7', '8', '9', '10', 'code'] }),
        column({ id: 12, name: '  ' }),
      ],
    });
    expect(partChoices(draft, { code: 'TEST code', name: 'TEST name' })).toEqual([
      { key: 'code', label: 'TEST code' },
      { key: 'name', label: 'TEST name' },
      { key: '7', label: 'TEST city' },
      { key: '8', label: 'TEST kind' },
    ]);
    expect(withoutLostParts(draft).columns.find((c) => c.id === 11)?.parts).toEqual(['7', '8', 'code']);
    expect(withoutLostParts(draft).columns[0]).toBe(draft.columns[0]);
  });

  it('turns a saved book into what the fields show and back into a request with its revision', () => {
    const draft = structureDraftOf(book);
    expect(draft.codeLen).toBe('5');
    expect(draft.columns.map((c) => [c.id, c.choices, c.hidden, c.hasData])).toEqual([
      [7, '', false, false],
      [8, 'a, b', false, true],
      [9, '', true, false],
    ]);

    const request = structureRequest(draft, book.lockVersion);
    expect(request).toMatchObject({ name: 'TEST book', codeLen: 5, codePad: true, nameLen: 200, lockVersion: 4 });
    expect(request.columns).toEqual([
      {
        id: 7,
        name: 'TEST city',
        type: 'text',
        textLen: 50,
        targetRefId: null,
        choices: [],
        required: false,
        hidden: false,
      },
      {
        id: 8,
        name: 'TEST kind',
        type: 'choice',
        textLen: null,
        targetRefId: null,
        choices: ['a', ' b'],
        required: false,
        hidden: false,
      },
      {
        id: 9,
        name: 'TEST bank',
        type: 'ref',
        textLen: null,
        targetRefId: 2,
        choices: [],
        required: false,
        hidden: true,
      },
    ]);
  });

  it('sends a length that is not a whole number as empty, so the server names the reason', () => {
    const request = structureRequest({ ...emptyStructureDraft(), name: 'TEST', codeLen: 'пять', nameLen: ' 12 ' });
    expect(request.codeLen).toBeNull();
    expect(request.nameLen).toBe(12);
    expect('lockVersion' in request).toBe(false);
  });
});

describe('rowRequest', () => {
  it('sends the typed values and leaves the composite column to the program', () => {
    const columns = [
      column({ id: 7 }),
      column({ id: 8, type: 'bool' }),
      column({ id: 9, type: 'composite', parts: ['7'] }),
    ];
    const edit = rowEditOf(row({ '7': 'TEST city', '9': 'TEST built before' }));
    expect(rowRequest(edit, columns)).toEqual({
      code: '00014',
      name: 'TEST row',
      vals: { '7': 'TEST city', '8': false },
    });
  });
});

describe('cellText', () => {
  it('shows nothing for an empty cell', () => {
    expect(cellText(column({}), row({}), WORDS)).toBe('');
    expect(cellText(column({}), row({ '7': '' }), WORDS)).toBe('');
  });

  it('shows yes and no, and a date as day.month.year', () => {
    expect(cellText(column({ type: 'bool' }), row({ '7': true }), WORDS)).toBe('да');
    expect(cellText(column({ type: 'bool' }), row({ '7': false }), WORDS)).toBe('нет');
    expect(cellText(column({ type: 'date' }), row({ '7': '2026-02-28' }), WORDS)).toBe('28.02.2026');
    expect(cellText(column({ type: 'number' }), row({ '7': 12.5 }), WORDS)).toBe('12.5');
  });

  it('shows a composite column by the text the program built and keeps in the row', () => {
    expect(cellText(column({ type: 'composite', parts: ['8'] }), row({ '7': 'TEST place region' }), WORDS)).toBe(
      'TEST place region',
    );
  });

  it('shows a link as "code — name", and says when the code is no longer in the other book', () => {
    const link = column({ type: 'ref', targetRefId: 2 });
    expect(cellText(link, row({ '7': '00014' }, { '7': 'TEST bank A' }), WORDS)).toBe('00014 — TEST bank A');
    expect(cellText(link, row({ '7': '00014' }, { '7': '' }), WORDS)).toBe('00014 — без названия');
    expect(cellText(link, row({ '7': '00099' }), WORDS)).toBe('00099 — нет в справочнике');
  });
});

describe('a refused save', () => {
  const problem: ProblemDetail = {
    title: 'Unprocessable',
    status: 422,
    code: 'VALIDATION_ERROR',
    detail: 'Строка не сохранена',
    errors: [
      { field: 'code', code: 'ROW_CODE_TAKEN', message: 'Код «00014» уже есть в справочнике' },
      { field: 'vals.7', code: 'VAL_REQUIRED', message: '«TEST city» не заполнено' },
    ],
  };

  it('lists every reason as the server worded it and names the fields', () => {
    expect(problemLines(problem)).toEqual(['Код «00014» уже есть в справочнике', '«TEST city» не заполнено']);
    expect([...problemFields(problem)]).toEqual(['code', 'vals.7']);
  });

  it('falls back to the text of the problem when no field is named', () => {
    const conflict: ProblemDetail = { title: 'Conflict', status: 409, code: 'CONFLICT', detail: 'В архив нельзя' };
    expect(problemLines(conflict)).toEqual(['В архив нельзя']);
    expect(problemFields(conflict).size).toBe(0);
  });
});
