import {
  SbpBookOption,
  SbpColumnChange,
  SbpColumnFormula,
  SbpColumnsView,
  SbpEmptyMode,
  SbpLoadColumn,
} from '../sbp-loads.api';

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

/**
 * The columns an empty cell of a link may be taken from: every loaded column but the column itself, with no look at
 * what they hold — a person knows the file. A column the file works out itself is not loaded, so it is not one.
 */
export function backupChoices(view: SbpColumnsView, column: SbpLoadColumn): SbpLoadColumn[] {
  return view.columns.filter((other) => other.letters !== column.letters && !other.hidden && other.role !== 'calc');
}

/**
 * What becomes of a row with an empty cell of a link. A column kept before the choice of three was there says it by
 * its older settings: a spare column — the value is taken from it; else "not required" — the row is loaded; else
 * it is not.
 */
export function emptyModeOf(column: SbpLoadColumn): SbpEmptyMode {
  if (column.empty) return column.empty;
  if (column.fb) return 'spare';
  return column.req === false ? 'load' : 'skip';
}

/** The letters of the spare column that is in force; empty — none. */
export function spareOf(column: SbpLoadColumn): string {
  return emptyModeOf(column) === 'spare' ? column.fb : '';
}

/** The start of the choice "by a kind of code": the key of the kind follows. */
export const SBP_BY_KIND = 'kind:';

/** The fields of a book a spare value may be looked for by: its code, its other codes, its name, any of them. */
export function spareByChoices(book: SbpBookOption | null): string[] {
  return ['code', ...(book?.kinds ?? []).map((kind) => SBP_BY_KIND + kind.key), 'name', 'any'];
}

/** A field of a book a spare value is looked for by, in the words that follow "look in the book … by". */
export function spareByPart(book: SbpBookOption | null, by: string): SbpColumnPart {
  if (by === 'name' || by === 'any') return { key: `sbp.cols.spare_by.${by}` };
  const kinds = book?.kinds ?? [];
  if (by.startsWith(SBP_BY_KIND)) {
    const kind = kinds.find((one) => one.key === by.slice(SBP_BY_KIND.length));
    return { key: 'sbp.cols.spare_by.kind', args: { name: kind?.name ?? '' } };
  }
  return { key: kinds.length ? 'sbp.cols.spare_by.code_own' : 'sbp.cols.spare_by.code' };
}

/** The name a column has in reports: of a link — the name of its field, of any other — its own. */
export function reportNameOf(view: SbpColumnsView, column: SbpLoadColumn): string {
  return isLink(column) ? fieldNameOf(view, column) : column.name;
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

/** The step lets a person go on when something is loaded. */
export function columnsReady(view: SbpColumnsView | null): boolean {
  return !!view && view.columns.some((column) => !column.hidden && column.role !== 'calc');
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

/** The name of the field of reports a link is: the name a person gave it, else the name of its book. */
export function fieldNameOf(view: SbpColumnsView, column: SbpLoadColumn): string {
  const book = bookOf(view, column);
  if (!book) return '';
  const roleId = targetOf(column.role)?.roleId ?? 0;
  return roleId ? (book.roles.find((role) => role.id === roleId)?.name ?? '') : book.mainRole;
}

/** The name of the field of a link when it is not the name of its book: the line of the column says it. */
export function roleNameOf(view: SbpColumnsView, column: SbpLoadColumn): string {
  const name = fieldNameOf(view, column);
  return name === bookOf(view, column)?.name ? '' : name;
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

/** Whether a column is one of several reports cannot tell apart; the server names none now. */
export function inConflict(view: SbpColumnsView, column: SbpLoadColumn): boolean {
  return view.conflicts.some((conflict) => conflict.letters.includes(column.letters));
}

/**
 * The settings of a column its line names: only what a person should see without opening the column — how the
 * values of a link are looked for and what becomes of its empty cells, a unit other than "as in the file", a text
 * that is a field of reports, what the file works the column out of. The name of the field of a link stands in the
 * column "name in reports".
 */
export function settingParts(view: SbpColumnsView, column: SbpLoadColumn): SbpColumnPart[] {
  const parts: SbpColumnPart[] = [];
  if (column.junk) parts.push({ key: 'sbp.cols.note.no_name' });
  if (column.hidden) return column.formula ? [...parts, formulaPart(column.formula)] : parts;
  if (isLink(column)) {
    parts.push(byPart(view, column));
    if (emptyModeOf(column) === 'skip') parts.push({ key: 'sbp.cols.detail.skip_empty' });
    const spare = spareOf(column);
    if (spare) parts.push({ key: 'sbp.cols.detail.backup', args: { col: spare } });
  }
  if (column.role === 'num' && column.unit !== 1) {
    parts.push({ key: column.unit === 1000 ? 'sbp.cols.unit.thousands' : 'sbp.cols.unit.millions' });
  }
  if (column.role === 'text' && column.inReports) parts.push({ key: 'sbp.cols.detail.in_reports' });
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
