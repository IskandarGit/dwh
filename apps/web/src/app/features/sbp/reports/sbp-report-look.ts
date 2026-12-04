import { SbpFormat, paintOf } from './sbp-report-format';
import { SbpReportSpec, SbpTableView, SbpValueKind } from './sbp-reports.api';
import { SbpTableRow, arrangeRows, formatCell } from './sbp-report-view';

/**
 * A counted report laid out one way for every report: a column of labels for every cut of the rows, a label
 * written once while the rows repeat it, the head by the cuts of the columns, one number of decimals for a value,
 * the widths of the columns by what stands in them. The rules read only the shape of the table; the format says
 * how many decimals a value has, how wide a column is and whether a label is repeated.
 */

/** What parts the keys of a column are joined with. */
const SEP = '\u0001';
export const TOTAL = '__total';

const VALUE_PAD = 24;
const LABEL_PAD = 26;
const GROUP_PAD = 22;
const GROUP_HEAD_MAX = 170;
const NESTED_INDENT = 18;
const LABEL_MIN_ALONE = 140;
const LABEL_MIN = 90;
const LABEL_MAX = 340;

/** A label longer than this is cut on the screen often enough to carry a hint with the whole of it. */
const HINT_FROM = 18;

/** How wide a text is, in pixels, in the plain or in the bold face of the table. */
export type SbpMeasure = (text: string, bold: boolean) => number;

/** A row of the table with what its cells show. */
export interface SbpLookRow extends SbpTableRow {
  /** What a format names the row with: the key of its line; of a group — the key of its first cut. */
  key: string;
  /** The row in words: its labels through a dot. */
  name: string;
  /** The grand total or a group: one label over all the columns of labels. */
  top: boolean;
  /** The labels with one left out where the row above carries it. */
  shown: string[];
  /** By the columns of numbers. */
  texts: string[];
  /** By the columns of numbers: 0 — a number or nothing, 1 — zero, 2 — below zero. */
  signs: number[];
}

/** A column of numbers: a value of a column of the table. */
export interface SbpLookColumn {
  col: number;
  value: number;
  /** What the cells of the column are classed with: the line before a group, the tint of a total. */
  cls: string;
}

/** A cell of the head. */
export interface SbpHeadCell {
  type: 'label' | 'group' | 'value';
  /** The column of the table it starts in, from 0; tells the cells of a row of the head apart. */
  col: number;
  colSpan: number;
  rowSpan: number;
  text: string;
  /** The whole name where the head shows a shorter one. */
  hint: string | null;
  /** The column of labels of a `label`; the column of the table of the others. */
  at: number;
  /** A cut of the columns that has cuts under it: its name stays in sight while its columns scroll. */
  upper: boolean;
  cls: string;
}

export interface SbpLook {
  rows: SbpLookRow[];
  /** The heads of the columns of labels. */
  heads: string[];
  /** The cells of the head by its rows. */
  head: SbpHeadCell[][];
  columns: SbpLookColumn[];
  /** The names of the values as the head shows them. */
  names: string[];
  kinds: SbpValueKind[];
  /** What a format names the values with. */
  keys: string[];
  /** How many decimals a value has; null — as it is, two at most. */
  decimals: (number | null)[];
  /** The longest number of every value, as it is written. */
  longest: string[];
  /** The last word of the head over every column of the table: its own cut or "total". */
  leaf: string[];
  colCuts: number;
  /** By the columns of the table: the keys of its cuts; a subtotal has its first cut alone, the total none. */
  colParts: string[][];
  /** By the columns of the table: "total" — the total of the columns, "sub" — a subtotal, "" — neither. */
  colTotals: ('total' | 'sub' | '')[];
  /** How the key of a cut of the columns reads. */
  partLabels: Record<string, string>;
  /** The name of the first field of the rows. */
  firstRowHead: string;
}

/** The widths of the columns, in pixels. */
export interface SbpLayout {
  /** The columns of labels. */
  labels: number[];
  /** The columns of the values, one for a value: the same in every column of the table. */
  values: number[];
  /** All the columns: the labels, then the numbers. */
  cols: number[];
  width: number;
}

/**
 * How many decimals a value has; null — as it is. The format says it for the value itself, else for its kind,
 * else — for a number — for the whole report. Where nothing is said: a count is whole, a percent has one, a ratio
 * two; a number has none when every number of the value in the report is whole, else two.
 */
export function decimalsOf(
  kind: SbpValueKind,
  value: number,
  rows: SbpTableRow[],
  format?: SbpFormat | null,
  key = '',
): number | null {
  if (format) {
    const own = paintOf(format, 'measures', key).dec ?? paintOf(format, 'kinds', kind).dec;
    if (own !== null && own !== undefined) return own;
    const asked = kind === 'num' ? format.dec : null;
    if (asked === 'asis') return null;
    if (asked && asked !== 'auto') return Number(asked);
  }
  if (kind === 'cnt') return 0;
  if (kind === 'pct') return 1;
  if (kind === 'ratio') return 2;
  for (const row of rows) {
    for (const cell of row.line.cells) {
      const number = cell[value];
      if (number !== null && number !== undefined && Math.abs(number - Math.round(number)) >= 1e-9) return 2;
    }
  }
  return 0;
}

/** A label the row above carries is written once: left out while everything before it repeats too. */
function once(labels: string[], above: string[] | null): string[] {
  let same = above !== null;
  return labels.map((label, at) => {
    same = same && above !== null && above[at] === label && at < labels.length - 1;
    return same ? '' : label;
  });
}

function partsOf(key: string, sub: boolean): string[] {
  if (key === TOTAL) return [];
  const parts = key.split(SEP);
  return sub ? [parts[0]] : parts;
}

/** The hint of a label: the whole of it, when it is long enough to be cut. */
export function hintOf(text: string): string | null {
  return text.length > HINT_FROM ? text : null;
}

/** The report laid out; `format` — the format in force, absent — the standard one. */
export function buildLook(
  table: SbpTableView,
  spec: SbpReportSpec,
  lang: string,
  totalWord: string,
  format?: SbpFormat | null,
): SbpLook {
  const arranged = arrangeRows(table, spec);
  const grouped = spec.rows.length >= 2 && spec.subRows;
  const values = table.shortValues.length;
  const colCuts = spec.cols.length;
  const kinds = table.kinds;
  const keys = table.valueKeys ?? table.values;
  const decimals = kinds.map((kind, value) => decimalsOf(kind, value, arranged, format, keys[value]));
  const repeat = !!format?.repeat;
  // Two values that read alike in short are told apart by their full names.
  const names = table.shortValues.map((name, at) =>
    table.shortValues.indexOf(name) !== table.shortValues.lastIndexOf(name) ? table.values[at] : name,
  );
  const heads = grouped
    ? [table.rowHeads[0] + ' · ' + table.rowHeads[1], ...table.rowHeads.slice(2)]
    : spec.rows.length
      ? table.rowHeads
      : [''];
  const colParts = table.cols.map((col) => partsOf(col.key, col.sub));
  const newGroup = table.cols.map(
    (col, at) => colCuts >= 2 && at > 0 && (col.key === TOTAL || colParts[at][0] !== colParts[at - 1][0]),
  );
  const isTotal = table.cols.map((col) => col.sub || (col.key === TOTAL && colCuts > 0));

  const columns: SbpLookColumn[] = [];
  table.cols.forEach((_, col) => {
    for (let value = 0; value < values; value++) {
      const first = value === 0 && col > 0;
      const cls =
        'num' +
        (first ? ' sbp-rpt-table__sep' : '') +
        (first && newGroup[col] ? ' sbp-rpt-table__sep--heavy' : '') +
        (isTotal[col] ? ' sbp-rpt-table__totalcol' : '');
      columns.push({ col, value, cls });
    }
  });

  const longest = kinds.map(() => '');
  const rows: SbpLookRow[] = [];
  let above: string[] | null = null;
  for (const row of arranged) {
    const top = row.kind === 'grand' || row.kind === 'group';
    const labels = row.kind === 'grand' ? [totalWord] : row.labels;
    const texts: string[] = [];
    const signs: number[] = [];
    for (const column of columns) {
      const number = row.line.cells[column.col]?.[column.value] ?? null;
      const text = formatCell(kinds[column.value], number, decimals[column.value], lang);
      if (text.length > longest[column.value].length) longest[column.value] = text;
      texts.push(text);
      signs.push(number === null ? 0 : number < 0 ? 2 : number === 0 ? 1 : 0);
    }
    const key = row.kind === 'grand' ? TOTAL : row.kind === 'group' ? row.line.key.split(SEP)[0] : row.line.key;
    const name = top ? labels[0] : row.line.labels.filter(Boolean).join(' · ');
    const shown = top || repeat ? labels : once(labels, above);
    rows.push({ ...row, labels, key, name, top, shown, texts, signs });
    above = top ? null : labels;
  }
  const partLabels: Record<string, string> = {};
  table.cols.forEach((col, at) => {
    if (col.key !== TOTAL) colParts[at].forEach((part, cut) => (partLabels[part] = col.labels[cut] ?? part));
  });
  const colTotals = table.cols.map((col) =>
    col.sub ? ('sub' as const) : col.key === TOTAL && colCuts > 0 ? ('total' as const) : ('' as const),
  );

  const leaf = table.cols.map((col) =>
    col.key === TOTAL || col.sub || !col.labels.length ? totalWord : col.labels[col.labels.length - 1],
  );
  const head = planHead(table, heads, names, colParts, newGroup, isTotal, colCuts, totalWord);
  const firstRowHead = table.rowHeads[0] ?? '';
  return {
    rows,
    heads,
    head,
    columns,
    names,
    kinds,
    keys,
    decimals,
    longest,
    leaf,
    colCuts,
    colParts,
    colTotals,
    partLabels,
    firstRowHead,
  };
}

/**
 * The head: a head for every column of labels; a row for every cut of the columns, where a cut joins the columns
 * under it; the names of the values under them. With no cut on the columns the head is one row.
 */
function planHead(
  table: SbpTableView,
  heads: string[],
  names: string[],
  colParts: string[][],
  newGroup: boolean[],
  isTotal: boolean[],
  colCuts: number,
  totalWord: string,
): SbpHeadCell[][] {
  const cols = table.cols;
  const values = names.length;
  const from = heads.length;
  const headRows = colCuts + 1;
  const rows: SbpHeadCell[][] = Array.from({ length: headRows }, () => []);
  const sep = (col: number) =>
    col > 0 ? ' sbp-rpt-table__sep' + (newGroup[col] ? ' sbp-rpt-table__sep--heavy' : '') : '';
  heads.forEach((text, at) => {
    const cls = 'sbp-rpt-table__lbl' + (at === heads.length - 1 ? ' sbp-rpt-table__lbl--last' : '');
    rows[0].push({ type: 'label', col: at, colSpan: 1, rowSpan: headRows, text, hint: null, at, upper: false, cls });
  });
  for (let cut = 0; cut < colCuts; cut++) {
    let at = 0;
    while (at < cols.length) {
      const col = cols[at];
      const column = from + at * values;
      const group = 'sbp-rpt-table__grp' + sep(at);
      if (col.key === TOTAL || col.sub) {
        // The total of the columns takes the rows of all the cuts; a subtotal — the rows under its own cut.
        const row = col.key === TOTAL ? 0 : 1;
        if (cut === row) {
          const cls = group + ' sbp-rpt-table__totalcol';
          const rowSpan = colCuts - row;
          rows[row].push({
            type: 'group',
            col: column,
            colSpan: values,
            rowSpan,
            text: totalWord,
            hint: null,
            at,
            upper: false,
            cls,
          });
        }
        at++;
        continue;
      }
      const prefix = colParts[at].slice(0, cut + 1).join(SEP);
      let next = at + 1;
      while (
        next < cols.length &&
        cols[next].key !== TOTAL &&
        (cols[next].sub
          ? cut === 0 && colParts[next][0] === prefix
          : colParts[next].slice(0, cut + 1).join(SEP) === prefix)
      ) {
        next++;
      }
      const upper = cut < colCuts - 1;
      const text = col.labels[cut] ?? '';
      rows[cut].push({
        type: 'group',
        col: column,
        colSpan: (next - at) * values,
        rowSpan: 1,
        text,
        hint: null,
        at,
        upper,
        cls: group + (upper ? ' sbp-rpt-table__grp--upper' : ''),
      });
      at = next;
    }
  }
  cols.forEach((_, at) => {
    names.forEach((text, value) => {
      const cls =
        'num sbp-rpt-table__measure' + (value === 0 ? sep(at) : '') + (isTotal[at] ? ' sbp-rpt-table__totalcol' : '');
      const hint = table.values[value] !== text ? table.values[value] : null;
      rows[headRows - 1].push({
        type: 'value',
        col: from + at * values + value,
        colSpan: 1,
        rowSpan: 1,
        text,
        hint,
        at,
        upper: false,
        cls,
      });
    });
  });
  return rows.map((cells) => cells.sort((one, other) => one.col - other.col));
}

/** "Fact / Plan": the slash is not torn off the first word when the name is wrapped. */
export function glue(text: string): string {
  return text.replace(/ \/ /g, '\u00a0/ ');
}

/** Capital letters take a little more room than the letters they are measured as. */
const UPPER = 1.07;

/**
 * How wide a head is: a head wrapped by words needs room for its longest word, one that is not wrapped — for the
 * whole of it.
 */
function headWidth(text: string, measure: SbpMeasure, format?: SbpFormat | null): number {
  const written = format?.upper ? text.toUpperCase() : text;
  const scale = format?.upper ? UPPER : 1;
  if (format?.wrap === false) return measure(written, true) * scale;
  return (
    Math.max(
      ...glue(written)
        .split(' ')
        .map((word) => measure(word, true)),
    ) * scale
  );
}

/**
 * The widths of the columns. A column of labels is as wide as its longest label, within limits; a value — as its
 * longest number or the longest word of its name; a group of columns leaves room for the longest word of its head.
 * A number is measured in the bold face: the totals are drawn bold, and a number must never be cut. A width the
 * format sets for a value or for a column of labels takes the place of the counted one.
 */
export function layoutLook(look: SbpLook, measure: SbpMeasure, format?: SbpFormat | null): SbpLayout {
  const single = look.heads.length === 1;
  const labels = look.heads.map((head, at) => {
    const own = format ? paintOf(format, 'labelW', String(at)).width : null;
    if (own) return own;
    let widest = headWidth(head, measure, format);
    const seen = new Set<string>();
    for (const row of look.rows) {
      if (row.top && (!single || at > 0)) continue;
      const text = row.top ? row.labels[0] : row.labels[at];
      const indent = at === 0 && row.kind === 'nested' ? NESTED_INDENT : 0;
      const id = (row.top ? 'b' : 'n') + indent + text;
      if (seen.has(id)) continue;
      seen.add(id);
      widest = Math.max(widest, measure(text, row.top) + indent);
    }
    return Math.max(single ? LABEL_MIN_ALONE : LABEL_MIN, Math.min(LABEL_MAX, Math.ceil(widest + LABEL_PAD)));
  });
  const values = look.names.map((name, value) => {
    const own = format ? paintOf(format, 'measures', look.keys[value]).width : null;
    if (own) return own;
    // The digits of a table are all as wide as a zero: a number is measured as so many zeros.
    const number = look.longest[value] ? measure(look.longest[value].replace(/\d/g, '0'), true) : 0;
    return Math.ceil(Math.max(number, headWidth(name, measure, format)) + VALUE_PAD);
  });
  const sum = values.reduce((one, other) => one + other, 0);
  const cols = labels.slice();
  for (const word of look.leaf) {
    const need = look.colCuts > 0 ? Math.min(headWidth(word, measure, format), GROUP_HEAD_MAX) + GROUP_PAD : 0;
    const more = need > sum && values.length ? Math.ceil((need - sum) / values.length) : 0;
    for (const width of values) cols.push(width + more);
  }
  return { labels, values, cols, width: cols.reduce((one, other) => one + other, 0) };
}

/** What of a format the rows of a laid-out report depend on: the decimals and whether a label is repeated. */
export function shapeKey(format: SbpFormat | null | undefined): string {
  if (!format) return '';
  const decimals = (paints: Record<string, { dec?: number | null }> | null | undefined) =>
    Object.entries(paints ?? {})
      .filter(([, paint]) => paint.dec !== null && paint.dec !== undefined)
      .map(([key, paint]) => `${key}=${paint.dec}`)
      .sort();
  return JSON.stringify([format.dec ?? '', !!format.repeat, decimals(format.kinds), decimals(format.measures)]);
}

/** A format with one more width in it: of a column of labels by its place, or of a value by its place. */
export function withWidth(
  format: SbpFormat | null | undefined,
  look: SbpLook,
  column: { kind: 'label' | 'value'; at: number; width: number },
): SbpFormat {
  const section = column.kind === 'label' ? 'labelW' : 'measures';
  const key = column.kind === 'label' ? String(column.at) : look.keys[column.at];
  const paints = { ...(format?.[section] ?? {}) };
  paints[key] = { ...paints[key], width: column.width };
  return { ...(format ?? {}), [section]: paints };
}

/** How many columns of labels stay in place: all of them while they take no more than half of the window. */
export function stuckLabels(layout: SbpLayout, room: number): number {
  const sum = layout.labels.reduce((one, other) => one + other, 0);
  return layout.labels.length === 1 || sum <= room * 0.5 ? layout.labels.length : 1;
}

/** A width told by the number of letters: for where there is nothing to measure a text with. */
export const roughMeasure: SbpMeasure = (text, bold) => text.length * 7.5 * (bold ? 1.07 : 1);
