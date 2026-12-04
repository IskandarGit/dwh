import { SbpLine, SbpReportSpec, SbpSourceView, SbpTableView, SbpValueKind } from './sbp-reports.api';

/** What parts the keys of a row are joined with. */
const SEP = '\u0001';

/** How many digits Excel keeps of a number. */
const DIGITS = 15;

/** A text of the dictionary with what is put into it. */
export interface SbpText {
  key: string;
  args?: Record<string, string | number>;
}

/**
 * A row of the table as the screen draws it.
 *
 * `grand` — the total of the report; `group` — the first cut with its subtotal; `nested` — a row under its group
 * (its first label takes the place of the group and its own); `plain` — a row of a report without groups.
 */
export interface SbpTableRow {
  kind: 'grand' | 'group' | 'nested' | 'plain';
  labels: string[];
  miss: boolean;
  line: SbpLine;
}

/**
 * A number rounded the way Excel shows it with so many decimals: taken to the fifteen digits Excel keeps, and a
 * half goes away from zero — 49.525 is 49.53. The screen and the file never differ in the last digit.
 */
export function roundTo(value: number, decimals: number): number {
  if (Math.abs(value) < 1e-9) return 0;
  // A number of fifteen digits and more has no decimals left to round.
  if (Math.abs(value) >= 1e15) return value;
  const kept = Math.abs(Number(value.toPrecision(DIGITS)));
  const rounded = Number(`${Math.round(Number(`${kept}e${decimals}`))}e-${decimals}`);
  const size = Number.isFinite(rounded) ? rounded : Math.round(kept * 10 ** decimals) / 10 ** decimals;
  return value < 0 ? -size : size;
}

/**
 * A number as the language of the reader writes it: "1 234,56". With `decimals` it has exactly so many; without —
 * two at most.
 */
export function formatNumber(value: number, lang: string, decimals?: number): string {
  const options =
    decimals === undefined
      ? { maximumFractionDigits: 2 }
      : { minimumFractionDigits: decimals, maximumFractionDigits: decimals };
  return new Intl.NumberFormat(lang, options).format(roundTo(value, decimals ?? 2) + 0);
}

/**
 * A cell of the table in words: a percent carries its sign, nothing is empty. `decimals` null — the number as it
 * is, two decimals at most.
 */
export function formatCell(kind: SbpValueKind, cell: number | null, decimals: number | null, lang: string): string {
  if (cell === null || cell === undefined) return '';
  return formatNumber(cell, lang, decimals ?? undefined) + (kind === 'pct' ? ' %' : '');
}

/** The key of a cut names what is not set, empty, not in the book or has no period. */
function isMissKey(key: string): boolean {
  return key === '__unset' || key === '__empty' || key === '__none' || key.startsWith('__missing:');
}

/**
 * The rows of the table in the order the screen shows them: the total first; with two cuts on the rows and
 * subtotals on — every group under a row of its own that carries the subtotal.
 */
export function arrangeRows(table: SbpTableView, spec: SbpReportSpec): SbpTableRow[] {
  const levels = spec.rows.length;
  const grouped = levels >= 2 && spec.subRows;
  const subs = new Map(table.lines.filter((line) => line.kind === 'sub').map((line) => [line.key, line]));
  const rows: SbpTableRow[] = [];
  let lastGroup: string | null = null;
  for (const line of table.lines) {
    if (line.kind === 'total') {
      rows.push({ kind: 'grand', labels: [], miss: false, line });
      continue;
    }
    if (line.kind === 'sub') continue;
    if (!grouped) {
      rows.push({ kind: 'plain', labels: line.labels, miss: line.miss, line });
      continue;
    }
    const group = line.key.split(SEP)[0];
    if (group !== lastGroup) {
      lastGroup = group;
      const sub = subs.get(group + SEP + '__sub');
      if (sub) rows.push({ kind: 'group', labels: [line.labels[0]], miss: isMissKey(group), line: sub });
    }
    rows.push({ kind: 'nested', labels: line.labels.slice(1), miss: line.miss, line });
  }
  return rows;
}

/** How a load took part in the report, in a few words. */
export function sourceHint(source: SbpSourceView, counted: boolean): SbpText[] {
  if (source.grey) return [{ key: 'sbp.reports.ui.src.grey', args: { why: source.reasons.join('; ') } }];
  if (!counted || !source.inReport) return [{ key: 'sbp.reports.ui.src.data_rows', args: { n: source.dataRows } }];
  const parts: SbpText[] = [{ key: 'sbp.reports.ui.src.used', args: { n: source.used } }];
  if (source.skipped) parts.push({ key: 'sbp.reports.ui.src.skipped', args: { n: source.skipped } });
  return parts;
}

/** How the sums of a load stand against the total of its file. */
export function totalText(source: SbpSourceView): SbpText {
  switch (source.totalState) {
    case 'none':
      return { key: 'sbp.reports.ui.src.total_none' };
    case 'empty':
      return { key: 'sbp.reports.ui.src.total_empty' };
    case 'bad':
      return { key: 'sbp.reports.ui.src.total_bad', args: { bad: source.totalBad, n: source.totalCols } };
    default:
      return { key: 'sbp.reports.ui.src.total_ok', args: { n: source.totalCols } };
  }
}

/** The title of a cell for "what it is made of": the labels of its row, then the label of its column. */
export function cellTitle(row: SbpTableRow, colLabel: string, totalWord: string): string {
  const head = row.kind === 'grand' ? totalWord : row.line.labels.filter(Boolean).join(' · ');
  return head + (colLabel ? ' · ' + colLabel : '');
}

/** Hands a file to the browser to save under the name given. */
export function saveFile(file: Blob, name: string): void {
  const url = URL.createObjectURL(file);
  try {
    const anchor = document.createElement('a');
    anchor.href = url;
    anchor.download = name;
    anchor.click();
  } finally {
    URL.revokeObjectURL(url);
  }
}
