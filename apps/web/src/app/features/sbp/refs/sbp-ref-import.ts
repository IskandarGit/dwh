import { SbpColumn, SbpSheetColumn, SbpSheetMapping } from '../sbp-refs.api';

/**
 * Where a column of a sheet goes: nowhere, to the code, to the name, to an own column of the book (`col:<id>`),
 * or to a new text column named by the header.
 */
export type SbpSheetTarget = 'skip' | 'code' | 'name' | 'new' | `col:${number}`;

/** Why a load cannot start yet; `name` is the header of the sheet column the reason is about. */
export interface SbpMappingProblem {
  key: 'sbp.import.target_twice';
  name: string;
}

/**
 * What happens when no column of the sheet is the code or the name; `name` is the composite column the rows will go
 * by.
 */
export interface SbpMappingNote {
  key: 'sbp.import.no_code' | 'sbp.import.no_name' | 'sbp.import.no_name_no_composite';
  name: string;
}

/**
 * The notes to show under the choice: the rows get their codes by number; a row without a name goes by the
 * composite column of the book, and a book without one leaves it nameless.
 */
export function mappingNotes(
  sheet: SbpSheetColumn[],
  targets: Record<number, SbpSheetTarget>,
  own: SbpColumn[],
): SbpMappingNote[] {
  const chosen = new Set(sheet.map((column) => targets[column.index] ?? 'skip'));
  const notes: SbpMappingNote[] = [];
  if (!chosen.has('code')) notes.push({ key: 'sbp.import.no_code', name: '' });
  if (!chosen.has('name')) {
    const composite = own.find((column) => !column.hidden && column.type === 'composite');
    notes.push(
      composite
        ? { key: 'sbp.import.no_name', name: composite.name }
        : { key: 'sbp.import.no_name_no_composite', name: '' },
    );
  }
  return notes;
}

/** The own columns a column of a sheet may fill: the shown ones a person types — not the composite ones. */
export function fillable(own: SbpColumn[]): SbpColumn[] {
  return own.filter((column) => !column.hidden && column.type !== 'composite');
}

/** The words a header of the code / of the name starts with, lower case; they come from the dictionary. */
export interface SbpGuessWords {
  code: string[];
  name: string[];
}

/** A dictionary entry "word, word, word" as a list of lower-case words. */
export function guessWords(entry: string): string[] {
  return entry
    .split(',')
    .map((word) => norm(word))
    .filter((word) => !!word);
}

/** Headers compare without case, outer spaces and runs of inner spaces. */
function norm(text: string): string {
  return text.trim().replace(/\s+/g, ' ').toLowerCase();
}

/**
 * The first guess a person then corrects: a header equal to the name of an own column goes to it; the first header
 * that reads as "code" / "name" goes to the code / the name; every other column becomes a new column of the book.
 */
export function guessTargets(
  sheet: SbpSheetColumn[],
  own: SbpColumn[],
  words: SbpGuessWords,
): Record<number, SbpSheetTarget> {
  const targets: Record<number, SbpSheetTarget> = {};
  const visible = fillable(own);
  const taken = new Set<SbpSheetTarget>();
  const take = (index: number, target: SbpSheetTarget): void => {
    targets[index] = target;
    taken.add(target);
  };
  for (const column of sheet) {
    const match = visible.find((candidate) => norm(candidate.name) === norm(column.name));
    if (match && !taken.has(`col:${match.id}`)) take(column.index, `col:${match.id}`);
  }
  const findFree = (starts: string[], exact: boolean): SbpSheetColumn | undefined =>
    sheet.find(
      (column) =>
        targets[column.index] === undefined &&
        starts.some((word) => (exact ? norm(column.name) === word : norm(column.name).startsWith(word))),
    );
  const code = findFree(words.code, true) ?? findFree(words.code, false);
  if (code) take(code.index, 'code');
  const name = findFree(words.name, true) ?? findFree(words.name, false);
  if (name) take(name.index, 'name');
  for (const column of sheet) {
    if (targets[column.index] === undefined) targets[column.index] = 'new';
  }
  return targets;
}

/**
 * The mapping the server takes, or the reason the load cannot start: nothing but "do not load" and "new column"
 * may be chosen twice. A sheet may have no column for the code (the program numbers the rows) and none for the
 * name (a row then goes by the composite column of the book).
 */
export function sheetMapping(
  sheetName: string,
  sheet: SbpSheetColumn[],
  targets: Record<number, SbpSheetTarget>,
): SbpSheetMapping | SbpMappingProblem {
  const seen = new Map<SbpSheetTarget, SbpSheetColumn>();
  const pairs: string[] = [];
  const fresh: number[] = [];
  for (const column of sheet) {
    const target = targets[column.index] ?? 'skip';
    if (target === 'skip') continue;
    if (target === 'new') {
      fresh.push(column.index);
      continue;
    }
    if (seen.has(target)) return { key: 'sbp.import.target_twice', name: column.name };
    seen.set(target, column);
    if (target.startsWith('col:')) pairs.push(`${target.slice(4)}:${column.index}`);
  }
  return {
    sheet: sheetName,
    codeColumn: seen.get('code')?.index ?? null,
    nameColumn: seen.get('name')?.index ?? null,
    columns: pairs.join(','),
    newColumns: fresh.join(','),
  };
}

export function isMappingProblem(value: SbpSheetMapping | SbpMappingProblem): value is SbpMappingProblem {
  return 'key' in value;
}
