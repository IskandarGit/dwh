import { SbpLine, SbpReportSpec, SbpSourceView, SbpSpecValue, SbpTableView } from './sbp-reports.api';

/** What parts the keys of a row are joined with. */
const SEP = '\u0001';

/** How many tints the groups of columns go through. */
const TINTS = 4;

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
 * A number as the language of the reader writes it, two decimals at most: "1 234,56".
 *
 * The number is rounded to hundredths first, the way the file for Excel rounds it: the screen and the file never
 * differ in the last digit. Adding zero turns "minus zero" into zero.
 */
export function formatNumber(value: number, lang: string): string {
  return new Intl.NumberFormat(lang, { maximumFractionDigits: 2 }).format(Math.round(value * 100) / 100 + 0);
}

/** A cell of the table in words: a ratio in percent carries its sign, a count is whole, nothing is empty. */
export function formatCell(value: SbpSpecValue | undefined, cell: number | null, lang: string): string {
  if (cell === null || cell === undefined) return '';
  if (value?.t === 'ratio') return formatNumber(cell, lang) + (value.pct ? ' %' : '');
  return formatNumber(cell, lang);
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
      if (sub) rows.push({ kind: 'group', labels: [line.labels[0]], miss: line.miss, line: sub });
    }
    rows.push({ kind: 'nested', labels: line.labels.slice(1), miss: line.miss, line });
  }
  return rows;
}

/** The tint of every column of the table: the totals have none, the others go through the tints in turn. */
export function columnTints(table: SbpTableView): number[] {
  let next = 0;
  return table.cols.map((col) => (col.key === '__total' || col.sub ? 0 : (next++ % TINTS) + 1));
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
