import { SbpCheckSum, SbpCheckView } from '../sbp-loads.api';

/** A text of the dictionary with what fills its placeholders. */
export interface SbpCheckText {
  key: string;
  args?: Record<string, string | number>;
}

/** What a person can do about a line of the table "what to fix". */
export type SbpCheckAction = { kind: 'column'; letters: string } | { kind: 'add'; code: string; bookId: number };

/**
 * A line of the table "what to fix": what is wrong (its parts are joined with a dot), where in the file — the column
 * and, after it, the numbers of the rows — in how many rows, and what to do. A value of a column stands under the
 * line of its column, as its child.
 */
export interface SbpCheckLine {
  what: SbpCheckText[];
  where: string;
  note: SbpCheckText | null;
  rows: number | null;
  action: SbpCheckAction | null;
  child: boolean;
}

/** How many codes of a column none of whose values is found are listed. */
export const SBP_NONE_FOUND_SHOWN = 10;

/** How many rows of totals the outcome names by their numbers. */
const TOTALS_SHOWN = 10;

const columnLabel = (letters: string, name: string): string => `${letters} · ${name}`;

/** The numbers of the first rows: "3, 8, 11", or the same with the count of all when there are more. */
function rowNumbers(rowNos: number[], rows: number): SbpCheckText {
  const shown = rowNos.join(', ');
  return rows > rowNos.length
    ? { key: 'sbp.check.action.rows_more', args: { rows: shown, n: rows } }
    : { key: 'sbp.check.action.rows', args: { rows: shown } };
}

function linkLines(view: SbpCheckView, pre: boolean): SbpCheckLine[] {
  const lines: SbpCheckLine[] = [];
  // The columns that lose the most rows go first; equal ones keep the order of the file.
  const links = [...view.links].filter((link) => link.bookId !== null).sort((a, b) => b.missingRows - a.missingRows);
  for (const link of links) {
    const where = columnLabel(link.col, link.name);
    const book = link.bookName ?? '';
    // Before loading, a link reports do not need can be made a text or left out.
    const action: SbpCheckAction | null = pre ? { kind: 'column', letters: link.col } : null;
    if (link.noneFound) {
      const codes =
        link.missing
          .slice(0, SBP_NONE_FOUND_SHOWN)
          .map((missing) => missing.code)
          .join(', ') + (link.missingCount > SBP_NONE_FOUND_SHOWN ? ' …' : '');
      lines.push({
        what: [{ key: 'sbp.check.what.none_found', args: { n: link.missingCount, book, codes } }],
        where,
        note: null,
        rows: link.missingRows,
        action,
        child: false,
      });
      continue;
    }
    lines.push({
      what: [{ key: 'sbp.check.err.missing', args: { n: link.missingCount, book } }],
      where,
      note: null,
      rows: link.missingRows,
      action,
      child: false,
    });
    const byName = link.by === 'name';
    for (const missing of link.missing) {
      // A value of the spare column says which column it stands in: it may be a name where the column holds codes.
      const what: SbpCheckText[] = [
        missing.via
          ? { key: 'sbp.check.err.spare_value', args: { code: missing.code, col: missing.via } }
          : { key: byName ? 'sbp.check.err.name' : 'sbp.check.err.code', args: { code: missing.code } },
      ];
      if (missing.lostZero) what.push({ key: 'sbp.check.what.lost_zero' });
      lines.push({
        what,
        where: '',
        note: null,
        rows: missing.rows,
        // A name cannot be added as a code, nor can a code of another kind or a value of the spare column: the
        // book is filled by its own screen.
        action:
          byName || link.kindName || link.bookId === null || missing.via
            ? null
            : { kind: 'add', code: missing.code, bookId: link.bookId },
        child: true,
      });
    }
    if (link.missingCount > link.missing.length) {
      const listed = link.missing.reduce((sum, missing) => sum + missing.rows, 0);
      lines.push({
        what: [{ key: 'sbp.check.what.more_values', args: { n: link.missingCount - link.missing.length } }],
        where: '',
        note: null,
        rows: link.missingRows - listed,
        action: null,
        child: true,
      });
    }
  }
  return lines;
}

function problemLines(view: SbpCheckView, pre: boolean): SbpCheckLine[] {
  return view.problems.map((problem) => {
    let what: SbpCheckText = { key: `sbp.check.what.${problem.why}` };
    if (problem.why === 'empty_key' && problem.fb) {
      what = { key: 'sbp.check.what.empty_key_spare', args: { fb: problem.fb } };
    }
    return {
      what: [what],
      where: columnLabel(problem.col, problem.name),
      note: rowNumbers(problem.rowNos, problem.rows),
      rows: problem.rows,
      // Before loading, what becomes of an empty code is a choice of the column: its panel is a click away.
      action: pre && problem.why === 'empty_key' ? { kind: 'column', letters: problem.col } : null,
      child: false,
    };
  });
}

/** A difference with its sign: "+30", "−60". */
function signed(diff: number, number: (value: number) => string): string {
  const sign = diff > 0 ? '+' : diff < 0 ? '−' : '';
  return sign + number(Math.abs(diff));
}

/**
 * The table "what to fix": the values that are not in the books, the rows with an empty code, with a text in place
 * of a number or a date and with no date of the period, and the columns whose sum differs from the total of the
 * file. What is left out with no fault — the rows of totals, the other cuts, the columns the file works out itself
 * — is not here: the outcome says it. `pre` — before the rows are loaded.
 */
export function checkLines(view: SbpCheckView, pre: boolean, number: (value: number) => string): SbpCheckLine[] {
  const lines = [...linkLines(view, pre), ...problemLines(view, pre)];
  for (const col of view.totalCheck?.cols ?? []) {
    if (col.ok) continue;
    lines.push({
      what: [
        {
          key: 'sbp.check.err.total_differs',
          args: { file: number(col.file), sum: number(col.sum), diff: signed(col.sum - col.file, number) },
        },
      ],
      where: columnLabel(col.col, view.columnNames[col.col] ?? ''),
      note: null,
      rows: null,
      action: null,
      child: false,
    });
  }
  return lines;
}

/** What the outcome says of the total of the file. */
export type SbpTotalState = 'none' | 'no_numbers' | 'bad' | 'ok';

export function totalState(view: SbpCheckView): SbpTotalState {
  const total = view.totalCheck;
  if (!total) return 'none';
  if (!total.cols.length) return 'no_numbers';
  return total.bad ? 'bad' : 'ok';
}

/** The rows can be loaded: there is something to load and the roles of the links are told apart. */
export function canLoad(view: SbpCheckView | null): boolean {
  return !!view && view.status === 'draft' && !view.blocked && view.conflicts.length === 0;
}

/**
 * A part of a line of the outcome: a text of the dictionary or, as a plain string, what joins two texts or is
 * written as it is (a date, the names of columns). `tip` — the explanation a person reads over the part; `id` —
 * the name the part is found by.
 */
export interface SbpOutPart {
  text: SbpCheckText | string;
  tip?: SbpCheckText;
  id?: string;
}

/** What a line of the outcome is about. */
export type SbpOutKind = 'load' | 'empty' | 'spare' | 'rejected' | 'sum' | 'total' | 'skipped' | 'calc';

/** A line of the outcome: its lead in bold and, after it, what explains it. */
export interface SbpOutLine {
  kind: SbpOutKind;
  /** Tells the lines of one kind apart: there is a line "with an empty value" per field of reports. */
  id?: string;
  tone: 'ok' | 'info' | 'warn' | 'bad' | 'quiet';
  lead: SbpCheckText;
  parts: SbpOutPart[];
}

/**
 * The rows that are left out with no fault — the rows of totals and the rows of the other cuts: what is read less
 * what is loaded and what is not loaded for a reason. The three numbers of the outcome always make what is read.
 */
export function skippedRows(view: SbpCheckView): number {
  return Math.max(0, view.read - view.loaded - view.rejectedCount);
}

/** Joins the items of a line with a dot between them. */
function joined(items: SbpOutPart[][]): SbpOutPart[] {
  return items.flatMap((item, index) => (index ? [{ text: ' · ' }, ...item] : item));
}

/** What is left out with no fault, an item per reason: the rows of totals with how they meet the sum, each cut. */
function skippedItems(view: SbpCheckView): SbpOutPart[][] {
  const items: SbpOutPart[][] = [];
  const state = totalState(view);
  if (view.totals.length || state !== 'none') {
    const item: SbpOutPart[] = [{ text: totalsText(view) }];
    if (state === 'no_numbers') item.push({ text: ', ' }, { text: { key: 'sbp.check.out.no_numbers' } });
    if (state === 'ok') {
      item.push(
        { text: ', ' },
        {
          text: { key: view.rejectedCount ? 'sbp.check.out.fits_with_rejected' : 'sbp.check.out.fits' },
          tip: { key: 'sbp.check.out.fits_hint', args: { total: view.totalCheck?.cols.length ?? 0 } },
          id: 'fits',
        },
      );
    }
    items.push(item);
    const bySum = view.totals.filter((total) => total.why.kind !== 'word').length;
    if (bySum) items.push([{ text: { key: 'sbp.check.out.totals_by_sum', args: { n: bySum } } }]);
  }
  view.cuts.forEach((cut, index) => {
    if (index + 1 === view.cut) return;
    const n = index + 1;
    items.push([
      {
        text: { key: 'sbp.check.out.cut', args: { n } },
        tip: { key: 'sbp.check.out.cut_hint', args: { n, cut: view.cut } },
        id: 'cut',
      },
      { text: ' ' },
      {
        text: cut.firstRow
          ? { key: 'sbp.check.out.cut_rows', args: { from: cut.firstRow, to: cut.lastRow } }
          : { key: 'sbp.check.out.cut_empty' },
      },
    ]);
  });
  return items;
}

/** How many number columns are named one by one: a sheet of a plan by months has dozens of them. */
export const SBP_SUMS_SHOWN = 3;

/** Two sums of a column are one number: what is less than a hundredth is the way a file keeps fractions. */
const sameSum = (sum: SbpCheckSum): boolean => Math.abs(sum.sum - sum.loaded) < 0.005;

/**
 * The sums of the number columns against the file: what all its rows of data sum to and what the loaded rows do, so
 * a person sees what the rows left out cost. Every column is named while they are few; of many, only the ones that
 * lose something — the first of them — or one line that all of them agree.
 */
function sumLines(view: SbpCheckView, pre: boolean, number: (value: number) => string): SbpOutLine[] {
  const sums = view.sums ?? [];
  const short = sums.filter((sum) => !sameSum(sum));
  if (sums.length > SBP_SUMS_SHOWN && !short.length) {
    return [
      {
        kind: 'sum',
        id: 'sum-all',
        tone: 'ok',
        lead: { key: 'sbp.check.out.sums_fit', args: { n: sums.length } },
        parts: [],
      },
    ];
  }
  const shown = (sums.length > SBP_SUMS_SHOWN ? short : sums).slice(0, SBP_SUMS_SHOWN);
  const lines = shown.map((sum): SbpOutLine => {
    const fits = sameSum(sum);
    return {
      kind: 'sum',
      id: `sum-${sum.col}`,
      tone: fits ? 'ok' : 'bad',
      lead: {
        key: pre ? 'sbp.check.out.sum_will' : 'sbp.check.out.sum_done',
        args: { name: sum.name, file: number(sum.sum), loaded: number(sum.loaded) },
      },
      parts: [
        {
          text: fits
            ? { key: 'sbp.check.out.sum_fits' }
            : { key: 'sbp.check.out.sum_short', args: { diff: number(sum.sum - sum.loaded) } },
        },
      ],
    };
  });
  const more = short.length - shown.filter((sum) => !sameSum(sum)).length;
  if (more > 0) {
    lines.push({
      kind: 'sum',
      id: 'sum-more',
      tone: 'bad',
      lead: { key: 'sbp.check.out.sums_more', args: { n: more } },
      parts: [],
    });
  }
  return lines;
}

/** How the rows of totals are named: the one total by its word and its row, several — by the numbers of the rows. */
function totalsText(view: SbpCheckView): SbpCheckText {
  const [first] = view.totals;
  if (!first) return { key: 'sbp.check.out.total_file' };
  if (view.totals.length === 1 && first.why.word) {
    return { key: 'sbp.check.out.total_word', args: { word: first.why.word, row: first.rowNo } };
  }
  const rows = view.totals
    .slice(0, TOTALS_SHOWN)
    .map((total) => total.rowNo)
    .join(', ');
  return view.totals.length > TOTALS_SHOWN
    ? { key: 'sbp.check.out.totals_more', args: { rows, n: view.totals.length } }
    : { key: 'sbp.check.out.totals', args: { rows } };
}

/**
 * The outcome of the check, a line per fate of the rows: how many are loaded, how many are not for a reason, how
 * many are left out with no fault — the three numbers make the number of the rows that are read. Between them, in
 * red — a total of the file that differs from the sum of the rows; after them — the columns the file works out
 * itself, which are columns, not rows. `pre` — before the rows are loaded; `loadedAt` — when they were, as it is
 * written; `number` writes a number as numbers are read. A text with `count` is one of a plural group.
 */
export function outcomeLines(
  view: SbpCheckView,
  pre: boolean,
  number: (value: number) => string,
  loadedAt = '',
): SbpOutLine[] {
  // A text with `count` is taken in the form its number asks for; who writes it writes the number as it is read.
  const counted = (key: string, count: number): SbpCheckText => ({ key, args: { count } });
  const state = totalState(view);
  const lines: SbpOutLine[] = [];

  const tail: SbpOutPart[][] = [];
  if (!view.rejectedCount && state !== 'bad') tail.push([{ text: { key: 'sbp.check.out.no_errors' }, id: 'clean' }]);
  if (!pre && loadedAt) tail.push([{ text: loadedAt, id: 'loaded-at' }]);
  lines.push({
    kind: 'load',
    tone: view.loaded ? 'ok' : 'warn',
    lead: view.loaded
      ? counted(pre ? 'sbp.check.out.will_load' : 'sbp.check.out.loaded', view.loaded)
      : { key: pre ? 'sbp.check.out.none_will' : 'sbp.check.out.none_loaded' },
    parts: tail.length ? [{ text: '· ' }, ...joined(tail)] : [],
  });

  // Of the rows that are loaded: the ones a field of reports has no value for, and the ones a spare column gave it.
  (view.emptyFields ?? []).forEach((field, index) => {
    lines.push({
      kind: 'empty',
      id: `empty-${index}`,
      tone: 'info',
      lead: { key: 'sbp.check.out.empty_field', args: { count: field.rows, name: field.name } },
      parts: [{ text: { key: 'sbp.check.out.empty_field_rest' } }],
    });
  });
  if (view.spareRows) {
    lines.push({ kind: 'spare', tone: 'info', lead: counted('sbp.check.out.via_spare', view.spareRows), parts: [] });
  }

  if (view.rejectedCount) {
    lines.push({
      kind: 'rejected',
      tone: 'warn',
      lead: counted(pre ? 'sbp.check.out.will_not' : 'sbp.check.out.not_loaded', view.rejectedCount),
      parts: [{ text: { key: 'sbp.check.out.errors_above' } }],
    });
  }

  lines.push(...sumLines(view, pre, number));

  if (state === 'bad' && view.totalCheck) {
    const bad = view.totalCheck.bad;
    lines.push({
      kind: 'total',
      tone: 'bad',
      lead: { key: 'sbp.check.out.total_bad' },
      parts: [
        {
          text: {
            key: 'sbp.check.out.total_bad_in',
            args: { count: bad, total: number(view.totalCheck.cols.length) },
          },
        },
      ],
    });
  }

  const skipped = skippedRows(view);
  if (skipped) {
    const items = skippedItems(view);
    lines.push({
      kind: 'skipped',
      tone: 'quiet',
      lead: counted(pre ? 'sbp.check.out.skipping' : 'sbp.check.out.skipped', skipped),
      parts: items.length ? [{ text: { key: 'sbp.check.out.not_error' } }, { text: ' ' }, ...joined(items)] : [],
    });
  }

  if (view.calc.length) {
    lines.push({
      kind: 'calc',
      tone: 'quiet',
      lead: counted('sbp.check.out.calc', view.calc.length),
      parts: [{ text: view.calc.map((column) => columnLabel(column.letters, column.name)).join(', ') }],
    });
  }
  return lines;
}
