import { describe, expect, it } from 'vitest';
import { ProblemDetail } from '@core/models/common.models';
import { SbpColumn, SbpRef, SbpRow } from '../sbp-refs.api';
import {
  cellText,
  emptyStructureDraft,
  newColumnDraft,
  problemFields,
  problemLines,
  structureDraftOf,
  structureRequest,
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
  ...patch,
});

const row = (vals: SbpRow['vals'], labels: SbpRow['labels'] = {}): SbpRow => ({
  id: 1,
  revision: 2,
  code: '00014',
  name: 'TEST row',
  label: 'TEST row',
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
