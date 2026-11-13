import { SbpBookOption, SbpColumnChange, SbpColumnFormula, SbpColumnsView, SbpLoadColumn } from '../sbp-loads.api';

/** The choice "not loaded" in the list "what it is": a column takes it in place of a role. */
export const SBP_SKIP = 'skip';

/** The roles a column takes besides a link to a reference book and a value the file works out. */
export const SBP_PLAIN_ROLES = ['num', 'date', 'id', 'text'] as const;

/** What one unit of a number of the file stands for. */
export const SBP_UNITS = [1, 1000, 1000000] as const;

const LINK = /^ref:(\d+)(?::(\d+))?$/;

/** The book and the role a link column points at; `roleId` 0 — the main role. */
export interface SbpColumnTarget {
  bookId: number;
  roleId: number;
}

export function targetOf(role: string): SbpColumnTarget | null {
  const parts = LINK.exec(role);
  return parts ? { bookId: Number(parts[1]), roleId: parts[2] ? Number(parts[2]) : 0 } : null;
}

export function isLink(column: SbpLoadColumn): boolean {
  return !column.hidden && targetOf(column.role) !== null;
}

/** What the list "what it is" shows as chosen: a link shows its book whatever its role. */
export function choiceOf(column: SbpLoadColumn): string {
  if (column.hidden) return SBP_SKIP;
  const target = targetOf(column.role);
  return target ? `ref:${target.bookId}` : column.role;
}

/** The change a choice in the list "what it is" makes. */
export function choiceChange(letters: string, choice: string): SbpColumnChange {
  return choice === SBP_SKIP ? { letters, hidden: true } : { letters, hidden: false, role: choice };
}

/** The role of a link after a role of its book is chosen; an empty choice — the main role. */
export function withBookRole(column: SbpLoadColumn, roleId: string): string {
  const target = targetOf(column.role);
  if (!target) return column.role;
  return roleId ? `ref:${target.bookId}:${roleId}` : `ref:${target.bookId}`;
}

export function bookOf(view: SbpColumnsView, column: SbpLoadColumn): SbpBookOption | null {
  const target = targetOf(column.role);
  return target ? (view.books.find((book) => book.id === target.bookId) ?? null) : null;
}

/** How many columns of each kind the sheet has: the line of counts above the table. */
export interface SbpColumnCounts {
  link: number;
  num: number;
  date: number;
  text: number;
  calc: number;
  skip: number;
}

export function countColumns(columns: SbpLoadColumn[]): SbpColumnCounts {
  const counts: SbpColumnCounts = { link: 0, num: 0, date: 0, text: 0, calc: 0, skip: 0 };
  for (const column of columns) {
    if (column.hidden) counts.skip++;
    else if (targetOf(column.role)) counts.link++;
    else if (column.role === 'num') counts.num++;
    else if (column.role === 'date') counts.date++;
    else if (column.role === 'calc') counts.calc++;
    else counts.text++;
  }
  return counts;
}

function columnIndex(letters: string): number {
  let index = 0;
  for (const letter of letters) index = index * 26 + (letter.charCodeAt(0) - 64);
  return index;
}

/** The columns of a sum in short: a run of neighbours as "C…H", a long list as its start and its end. */
export function lettersText(letters: string[]): { text: string; count: number; short: boolean } {
  const run = letters.every((one, at) => at === 0 || columnIndex(one) === columnIndex(letters[at - 1]) + 1);
  if (run && letters.length > 2) {
    return { text: `${letters[0]}…${letters[letters.length - 1]}`, count: letters.length, short: true };
  }
  if (letters.length <= 12) return { text: letters.join(', '), count: letters.length, short: false };
  return {
    text: `${letters.slice(0, 3).join(', ')}, …, ${letters[letters.length - 1]}`,
    count: letters.length,
    short: true,
  };
}

/** A ratio as a person reads it: "C / D" or "C / D × 100". */
export function ratioText(formula: SbpColumnFormula): string {
  return `${formula.a ?? '?'} / ${formula.b ?? '?'}${formula.pct ? ' × 100' : ''}`;
}

/** The columns an empty cell of a link may be taken from: loaded ones that are not numbers, dates or worked out. */
export function backupChoices(view: SbpColumnsView, column: SbpLoadColumn): SbpLoadColumn[] {
  return view.columns.filter(
    (other) =>
      other.letters !== column.letters &&
      !other.hidden &&
      other.role !== 'num' &&
      other.role !== 'date' &&
      other.role !== 'calc',
  );
}

/** The changes that leave only the marked columns loaded. */
export function hideOthers(columns: SbpLoadColumn[], marked: ReadonlySet<string>): SbpColumnChange[] {
  return columns
    .filter((column) => !column.hidden && !marked.has(column.letters))
    .map((column) => ({ letters: column.letters, hidden: true }));
}

/** The changes that give every marked column one choice of "what it is". */
export function applyToMarked(
  columns: SbpLoadColumn[],
  marked: ReadonlySet<string>,
  choice: string,
): SbpColumnChange[] {
  return columns.filter((column) => marked.has(column.letters)).map((column) => choiceChange(column.letters, choice));
}

/** The step lets a person go on when no two columns point at one book with no role, and something is loaded. */
export function columnsReady(view: SbpColumnsView | null): boolean {
  return (
    !!view && view.conflicts.length === 0 && view.columns.some((column) => !column.hidden && column.role !== 'calc')
  );
}
