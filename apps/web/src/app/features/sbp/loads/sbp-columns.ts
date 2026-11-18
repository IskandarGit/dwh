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

/** A text of the dictionary with what fills its placeholders, or a text given as it is (a name from a book). */
export type SbpColumnPart = { key: string; args?: Record<string, string | number> } | { text: string };

/** The symbol that stands before "what it is" in the line of a column. */
export function whatIcon(column: SbpLoadColumn): string {
  if (column.hidden) return 'visibility_off';
  if (targetOf(column.role)) return 'link';
  if (column.role === 'num') return 'tag';
  if (column.role === 'date') return 'calendar_today';
  if (column.role === 'id') return 'pin';
  return column.role === 'calc' ? 'functions' : 'notes';
}

/** The name of the role a link stands in: of its book, when the book tells roles apart; else nothing. */
export function roleNameOf(view: SbpColumnsView, column: SbpLoadColumn): string {
  const book = bookOf(view, column);
  if (!book?.rolesOn) return '';
  const roleId = targetOf(column.role)?.roleId ?? 0;
  return roleId ? (book.roles.find((role) => role.id === roleId)?.name ?? '') : book.mainRole;
}

/** How the values of a link are looked for, in words. */
export function byPart(view: SbpColumnsView, column: SbpLoadColumn): SbpColumnPart {
  if (column.by === 'name') return { key: 'sbp.cols.by.name' };
  const kinds = bookOf(view, column)?.kinds ?? [];
  const kind = kinds.find((one) => one.key === column.kind);
  if (kind) return { key: 'sbp.cols.by.kind', args: { name: kind.name } };
  return { key: kinds.length ? 'sbp.cols.by.code_own' : 'sbp.cols.by.code' };
}

/** What the file works a column out of, in words: a sum of columns or a ratio of two. */
function formulaPart(formula: SbpColumnFormula): SbpColumnPart {
  return formula.kind === 'sum'
    ? { key: 'sbp.cols.detail.sum', args: { cols: lettersText(formula.cols ?? []).text } }
    : { key: 'sbp.cols.detail.ratio', args: { formula: ratioText(formula) } };
}

/** Whether a column is one of two that point at one book in one role. */
export function inConflict(view: SbpColumnsView, column: SbpLoadColumn): boolean {
  return view.conflicts.some((conflict) => conflict.letters.includes(column.letters));
}

/**
 * The settings of a column its line names: only what a person should see without opening the column — the role of a
 * link and how its values are looked for, a unit other than "as in the file", what the file works the column out of.
 */
export function settingParts(view: SbpColumnsView, column: SbpLoadColumn): SbpColumnPart[] {
  const parts: SbpColumnPart[] = [];
  if (column.junk) parts.push({ key: 'sbp.cols.note.no_name' });
  if (column.hidden) return column.formula ? [...parts, formulaPart(column.formula)] : parts;
  if (isLink(column)) {
    const role = roleNameOf(view, column);
    if (role) parts.push({ text: role });
    parts.push(byPart(view, column));
    if (column.req === false) parts.push({ key: 'sbp.cols.detail.optional' });
    if (column.fb) parts.push({ key: 'sbp.cols.detail.backup', args: { col: column.fb } });
  }
  if (column.role === 'num' && column.unit !== 1) {
    parts.push({ key: column.unit === 1000 ? 'sbp.cols.unit.thousands' : 'sbp.cols.unit.millions' });
  }
  if (column.role === 'calc' && column.formula) {
    parts.push({ key: 'sbp.cols.detail.formula_fit', args: { ok: column.formula.ok, rows: column.formula.rows } });
  }
  return parts;
}

/** A number of the file written with a long fraction: Excel keeps what a person never typed. */
const LONG_FRACTION = /^-?\d+\.\d{3,}$/;

/**
 * A first value of a column as a person reads it. A number with a long fraction is rounded to two digits and its
 * thousands are set apart; everything else — a code, a name, a short number — stays as the file gives it.
 */
export function exampleText(value: string, lang: string): string {
  if (!LONG_FRACTION.test(value)) return value;
  return new Intl.NumberFormat(lang, { minimumFractionDigits: 2, maximumFractionDigits: 2 }).format(Number(value));
}
