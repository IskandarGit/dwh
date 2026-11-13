import { describe, expect, it } from 'vitest';
import { SbpColumn, SbpSheetColumn } from '../sbp-refs.api';
import { guessTargets, guessWords, isMappingProblem, sheetMapping } from './sbp-ref-import';

const own = (id: number, name: string, hidden = false): SbpColumn => ({
  id,
  name,
  type: 'text',
  textLen: 50,
  targetRefId: null,
  choices: [],
  required: false,
  hidden,
  hasData: false,
});

const WORDS = { code: guessWords('код, Code , kod'), name: guessWords('название,наименование, name') };

const sheet = (...names: string[]): SbpSheetColumn[] => names.map((name, index) => ({ index, name, samples: [] }));

describe('guessTargets', () => {
  it('sends headers to the code, the name and the own column of the same name; the rest become new columns', () => {
    const targets = guessTargets(
      sheet('Код', 'Название', ' test  ГОРОД ', 'TEST регион'),
      [own(7, 'TEST город')],
      WORDS,
    );
    expect(targets).toEqual({ 0: 'code', 1: 'name', 2: 'col:7', 3: 'new' });
  });

  it('takes a header that only starts with the word when no header equals it', () => {
    const targets = guessTargets(sheet('TEST №', 'Код банка', 'Наименование банка'), [], WORDS);
    expect(targets).toEqual({ 0: 'new', 1: 'code', 2: 'name' });
  });

  it('prefers the header that equals the word and takes the code once', () => {
    const targets = guessTargets(sheet('Код области', 'Код', 'Название'), [], WORDS);
    expect(targets).toEqual({ 0: 'new', 1: 'code', 2: 'name' });
  });

  it('does not send a header to a hidden column and leaves the code unset when no header reads as one', () => {
    const targets = guessTargets(sheet('TEST а', 'TEST б'), [own(7, 'TEST а', true)], WORDS);
    expect(targets).toEqual({ 0: 'new', 1: 'new' });
  });
});

describe('sheetMapping', () => {
  const columns = sheet('TEST код', 'TEST имя', 'TEST город', 'TEST регион', 'TEST лишнее');

  it('builds what the server takes: indexes, "column id:index" pairs and the new columns', () => {
    const mapping = sheetMapping('TEST лист', columns, { 0: 'code', 1: 'name', 2: 'col:7', 3: 'new', 4: 'skip' });
    expect(mapping).toEqual({ sheet: 'TEST лист', codeColumn: 0, nameColumn: 1, columns: '7:2', newColumns: '3' });
  });

  it('refuses to start without a column for the code or for the name', () => {
    const mapping = sheetMapping('TEST лист', columns, { 0: 'code', 1: 'new' });
    expect(isMappingProblem(mapping) && mapping.key).toBe('sbp.import.need_code_name');
  });

  it('refuses one purpose chosen for two sheet columns and names the second of them', () => {
    const mapping = sheetMapping('TEST лист', columns, { 0: 'code', 1: 'name', 2: 'col:7', 3: 'col:7' });
    expect(mapping).toEqual({ key: 'sbp.import.target_twice', name: 'TEST регион' });
  });

  it('lets several sheet columns become new columns or stay out', () => {
    const mapping = sheetMapping('TEST лист', columns, { 0: 'code', 1: 'name', 2: 'new', 3: 'new' });
    expect(mapping).toEqual({ sheet: 'TEST лист', codeColumn: 0, nameColumn: 1, columns: '', newColumns: '2,3' });
  });
});
