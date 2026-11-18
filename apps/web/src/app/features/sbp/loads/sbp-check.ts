import { SbpCheckView } from '../sbp-loads.api';

/** A text of the dictionary with what fills its placeholders. */
export interface SbpCheckText {
  key: string;
  args?: Record<string, string | number>;
}

/** What a person can do about a line of the table "not loaded". */
export type SbpCheckAction = { kind: 'column'; letters: string } | { kind: 'add'; code: string; bookId: number };

/**
 * A line of the table "not loaded": the column, what is wrong (its parts are joined with a dot), in how many rows,
 * what to do and a note.
 */
export interface SbpCheckLine {
  col: string;
  what: SbpCheckText[];
  rows: number | null;
  action: SbpCheckAction | null;
  note: SbpCheckText | null;
}

/** How many codes of a column none of whose values is found are listed. */
export const SBP_NONE_FOUND_SHOWN = 10;

const columnLabel = (letters: string, name: string): string => `${letters} · ${name}`;

const rowsNote = (pre: boolean): SbpCheckText => ({
  key: pre ? 'sbp.check.action.rows_will_not' : 'sbp.check.action.rows_not_loaded',
});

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
    const col = columnLabel(link.col, link.name);
    const book = link.bookName ?? '';
    // Before loading, a link reports do not need can be made a text or left out.
    const action: SbpCheckAction | null = pre ? { kind: 'column', letters: link.col } : null;
    const note = rowsNote(pre);
    if (link.noneFound) {
      const codes =
        link.missing
          .slice(0, SBP_NONE_FOUND_SHOWN)
          .map((missing) => missing.code)
          .join(', ') + (link.missingCount > SBP_NONE_FOUND_SHOWN ? ' …' : '');
      lines.push({
        col,
        what: [{ key: 'sbp.check.what.none_found', args: { n: link.missingCount, book, codes } }],
        rows: link.missingRows,
        action,
        note,
      });
      continue;
    }
    lines.push({
      col,
      what: [
        {
          key: pre ? 'sbp.check.what.missing_pre' : 'sbp.check.what.missing_post',
          args: { n: link.missingCount, book },
        },
      ],
      rows: link.missingRows,
      action,
      note,
    });
    const byName = link.by === 'name';
    for (const missing of link.missing) {
      const what: SbpCheckText[] = [
        { key: byName ? 'sbp.check.what.no_name' : 'sbp.check.what.no_code', args: { code: missing.code, book } },
      ];
      if (missing.lostZero) what.push({ key: 'sbp.check.what.lost_zero' });
      lines.push({
        col,
        what,
        rows: missing.rows,
        // A name cannot be added as a code, nor can a code of another kind: the book is filled by its own screen.
        action:
          byName || link.kindName || link.bookId === null
            ? null
            : { kind: 'add', code: missing.code, bookId: link.bookId },
        note: rowsNote(pre),
      });
    }
    if (link.missingCount > link.missing.length) {
      const listed = link.missing.reduce((sum, missing) => sum + missing.rows, 0);
      lines.push({
        col,
        what: [{ key: 'sbp.check.what.more_values', args: { n: link.missingCount - link.missing.length } }],
        rows: link.missingRows - listed,
        action: null,
        note: null,
      });
    }
  }
  return lines;
}

function problemLines(view: SbpCheckView): SbpCheckLine[] {
  return view.problems.map((problem) => {
    let what: SbpCheckText = { key: `sbp.check.what.${problem.why}` };
    if (problem.why === 'empty_key' && problem.fb) {
      what = { key: 'sbp.check.what.empty_key_spare', args: { fb: problem.fb } };
    }
    return {
      col: columnLabel(problem.col, problem.name),
      what: [what],
      rows: problem.rows,
      action: null,
      note: rowNumbers(problem.rowNos, problem.rows),
    };
  });
}

function restLines(view: SbpCheckView): SbpCheckLine[] {
  const lines: SbpCheckLine[] = [];
  if (view.totals.length) {
    const bySum = view.totals.filter((total) => total.why.kind !== 'word').length;
    const rowNos = view.totals.map((total) => total.rowNo);
    lines.push({
      col: '—',
      what: [bySum ? { key: 'sbp.check.what.totals_by_sum', args: { n: bySum } } : { key: 'sbp.check.what.totals' }],
      rows: view.totals.length,
      action: null,
      note: rowNumbers(rowNos.slice(0, 10), rowNos.length),
    });
  }
  for (const column of view.calc) {
    lines.push({
      col: columnLabel(column.letters, column.name),
      what: [{ key: 'sbp.check.what.calc' }],
      rows: null,
      action: null,
      note: { key: 'sbp.check.action.not_loaded' },
    });
  }
  view.cuts.forEach((cut, index) => {
    if (index + 1 === view.cut) return;
    lines.push({
      col: '—',
      what: [
        cut.firstRow
          ? { key: 'sbp.check.what.cut', args: { n: index + 1, from: cut.firstRow, to: cut.lastRow } }
          : { key: 'sbp.check.what.cut_empty', args: { n: index + 1 } },
      ],
      rows: view.otherCutRows,
      action: null,
      note: { key: 'sbp.check.action.cut_loaded', args: { n: view.cut } },
    });
  });
  return lines;
}

/**
 * The table "not loaded": the values that are not in the books, the rows with an empty code, with a text in place
 * of a number or a date and with no date of the period, the rows of totals, the columns the file works out itself,
 * the other cuts and the columns whose sum differs from the total of the file. `pre` — before the rows are loaded.
 */
export function checkLines(view: SbpCheckView, pre: boolean, number: (value: number) => string): SbpCheckLine[] {
  const lines = [...linkLines(view, pre), ...problemLines(view), ...restLines(view)];
  for (const col of view.totalCheck?.cols ?? []) {
    if (col.ok) continue;
    lines.push({
      col: columnLabel(col.col, view.columnNames[col.col] ?? ''),
      what: [
        {
          key: 'sbp.check.what.total_differs',
          args: { file: number(col.file), sum: number(col.sum), diff: number(col.sum - col.file) },
        },
      ],
      rows: null,
      action: null,
      note: null,
    });
  }
  return lines;
}

/** What the tile "total of the file" says. */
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
 * What the line of the outcome says of the total of the file: that it fits, differs or has no numbers, and — after
 * it — that the total is met only together with the rows that are not loaded. Nothing for a file with no total.
 */
export function totalParts(view: SbpCheckView): SbpCheckText[] {
  const total = view.totalCheck;
  if (!total) return [];
  if (!total.cols.length) return [{ key: 'sbp.check.sum.total_no_numbers' }];
  if (total.bad) return [{ key: 'sbp.check.sum.total_bad', args: { bad: total.bad, total: total.cols.length } }];
  const ok: SbpCheckText = { key: 'sbp.check.summary.total_ok', args: { total: total.cols.length } };
  return view.rejectedCount ? [ok, { key: 'sbp.check.summary.total_with_rejected' }] : [ok];
}
