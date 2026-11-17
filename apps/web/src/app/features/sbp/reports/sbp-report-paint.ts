import {
  SBP_FONTS,
  SbpFormat,
  SbpPaint,
  SbpTarget,
  hasOwnColors,
  paintOf,
  pick,
  sameFormat,
} from './sbp-report-format';
import { SbpHeadCell, SbpLook, SbpLookRow } from './sbp-report-look';
import { SbpText } from './sbp-report-view';

/**
 * A laid-out report painted by a format: what every part of it is drawn with, which part a click picks, and where
 * the picked part is on the screen.
 *
 * `plain` — the standard format with nothing changed: the report is drawn by the classes of the screen alone, as
 * it always was. `themed` — the standard colours with other settings: the colours still come from the theme of
 * the screen, light or dark. `sheet` — the format has a colour of its own: the report is drawn as a sheet, on
 * white, in the exact colours of the format, so a fill reads the same in either theme.
 */
export type SbpPaintMode = 'plain' | 'themed' | 'sheet';

export interface SbpPainted {
  mode: SbpPaintMode;
  /** The classes of the table, after its own one. */
  classes: string;
  /** The style of the table: the font, the size, the colours of its lines; null — nothing to set. */
  table: string | null;
  /** What the report lies on when it is drawn as a sheet: white in either theme; null — the surface of the screen. */
  paper: string | null;
  title: string | null;
  sub: string | null;
  showSub: boolean;
  stickyTotal: boolean;
  /** By the rows of the head, by its cells. */
  head: string[][];
  /** By the rows: the style of the labels of the row. */
  labels: string[];
  /** By the rows, by the columns of numbers. */
  cells: string[][];
}

/** The colours of the standard format as the theme of the screen names them. */
const THEME: Record<string, string> = {
  '#EEF2F7': 'var(--bg-hover)',
  '#1F2A37': 'var(--text-main)',
  '#111827': 'var(--text-main)',
  '#667085': 'var(--text-muted)',
  '#DCE6F5': 'var(--primary-subtle)',
  '#F3F6FA': 'var(--bg-hover)',
  '#F8FAFC': 'var(--bg-app)',
  '#8A5A00': 'var(--warning-text)',
  '#A3ABB8': 'var(--text-light)',
  '#C0392B': 'var(--danger-text)',
  '#E3E7ED': 'var(--border-subtle)',
  '#C5CCD6': 'var(--border-color)',
};

const SHEET_PAPER = '#FFFFFF';
const SHEET_INK = '#1F2A37';
const BOLD = 600;
/** The name of a report is heavier than a bold cell: the weight the screen always wrote it in. */
const TITLE_BOLD = 700;
/** The sizes the screen writes the name of a report and the line under it in, in rem, under the standard format. */
const TITLE_REM = 1.125;
const SUB_REM = 0.8125;

/**
 * The size of a line above the table: the size of the screen, larger or smaller by as much as the format asks
 * for a size other than the standard one; nothing — the same size, the class of the screen gives it.
 */
function lineSize(rem: number, asked: number, usual: number): string {
  return asked === usual ? '' : `font-size:${+((rem * asked) / usual).toFixed(4)}rem;`;
}
const PLAIN: SbpPainted = {
  mode: 'plain',
  classes: '',
  table: null,
  paper: null,
  title: null,
  sub: null,
  showSub: true,
  stickyTotal: true,
  head: [],
  labels: [],
  cells: [],
};

/** The part a kind of row is painted as. */
function rowPart(row: SbpLookRow): string {
  return row.kind === 'plain' ? 'row' : row.kind;
}

/**
 * What a number of the table is painted with. The order of the rules is one for every report: the kind of the row,
 * the kind of the value, the value, the groups of its column, the column of a total or of a subtotal, the row of a
 * subtotal or of the total, the row of what is not in a book, the row itself.
 */
export function cellPaint(format: SbpFormat, look: SbpLook, row: SbpLookRow, col: number, value: number): SbpPaint {
  const paint: SbpPaint = {};
  if (!row.top) pick(paint, paintOf(format, 'parts', rowPart(row)));
  pick(paint, paintOf(format, 'kinds', look.kinds[value]));
  pick(paint, paintOf(format, 'measures', look.keys[value]));
  for (const part of look.colParts[col]) pick(paint, paintOf(format, 'groups', part));
  if (look.colTotals[col] === 'sub') pick(paint, paintOf(format, 'parts', 'subcol'));
  else if (look.colTotals[col] === 'total') pick(paint, paintOf(format, 'parts', 'totalcol'));
  if (row.top) pick(paint, paintOf(format, 'parts', rowPart(row)));
  if (row.miss) pick(paint, paintOf(format, 'parts', 'miss'));
  pick(paint, paintOf(format, 'rows', row.key));
  return paint;
}

/** What the labels of a row are painted with: the columns of labels, the kind of the row, the row itself. */
export function labelPaint(format: SbpFormat, row: SbpLookRow): SbpPaint {
  const paint: SbpPaint = {};
  pick(paint, paintOf(format, 'parts', 'label'));
  pick(paint, paintOf(format, 'parts', rowPart(row)));
  if (row.miss) pick(paint, paintOf(format, 'parts', 'miss'));
  pick(paint, paintOf(format, 'rows', row.key));
  return paint;
}

/** Paints a laid-out report; `standard` — the standard format, to tell what the format changes. */
export function paintLook(look: SbpLook, format: SbpFormat | null, standard: SbpFormat | null): SbpPainted {
  if (!format || !standard || sameFormat(format, standard)) return PLAIN;
  const sheet = hasOwnColors(format, standard);
  const tint = (color: string) => (sheet ? color : (THEME[color.toUpperCase()] ?? color));
  const paper = sheet ? SHEET_PAPER : 'var(--bg-surface)';
  const ink = sheet ? SHEET_INK : 'var(--text-main)';
  const css = (paint: SbpPaint, more = '') =>
    `background-color:${paint.fill ? tint(paint.fill) : paper};color:${paint.color ? tint(paint.color) : ink};` +
    `font-weight:${paint.bold ? BOLD : 400};font-style:${paint.italic ? 'italic' : 'normal'};${more}`;
  const family = SBP_FONTS[format.font ?? 'std'] ?? '';
  const font = family ? `font-family:${family};` : '';
  const size = format.size ?? 13;
  // The name of the report and the line under it keep the sizes of the screen while the format asks for the
  // standard ones — a change of a colour or of a width must not make them larger — and grow with the format.
  const titleFont = lineSize(TITLE_REM, format.titleSize ?? 19, standard.titleSize ?? 19);
  const subFont = lineSize(SUB_REM, size, standard.size ?? 13);

  const headPart = paintOf(format, 'parts', 'head');
  const head = look.head.map((cells) =>
    cells.map((cell) => css(cell.type === 'value' ? paintOf(format, 'parts', 'head2') : headPart)),
  );
  const labels: string[] = [];
  const cells: string[][] = [];
  const known = new Map<string, string>();
  const negative = format.negColor ?? SHEET_INK;
  const zero = format.zeroColor ?? SHEET_INK;
  for (const row of look.rows) {
    labels.push(css(labelPaint(format, row)));
    const own = paintOf(format, 'rows', row.key);
    const kind = row.kind + (row.miss ? 'm' : '') + (Object.keys(own).length ? '#' + row.key : '');
    cells.push(
      look.columns.map((column, at) => {
        const sign = row.signs[at];
        const id = `${kind}|${at}|${sign}`;
        let style = known.get(id);
        if (style === undefined) {
          const paint = cellPaint(format, look, row, column.col, column.value);
          // A number below zero has the colour of its own; a zero is paler unless its part has a colour.
          if (sign === 2) paint.color = negative;
          else if (sign === 1 && !paint.color) paint.color = zero;
          style = css(paint);
          known.set(id, style);
        }
        return style;
      }),
    );
  }
  const classes =
    ' sbp-rpt-table--own' +
    (format.grid === 'full' ? ' sbp-rpt-table--full' : '') +
    (format.upper ? ' sbp-rpt-table--upper' : '') +
    (format.wrap === false ? ' sbp-rpt-table--nowrap' : '') +
    (format.wrapLabels ? ' sbp-rpt-table--wrap-labels' : '');
  const table =
    font +
    `--sbp-f-size:${size}px;--sbp-f-row:${format.rowH ?? 30}px;` +
    `--sbp-f-grid:${tint(format.gridColor ?? '#E3E7ED')};--sbp-f-sep:${tint(format.sepColor ?? '#C5CCD6')};` +
    `--sbp-f-align:${format.align === 'center' ? 'center' : 'right'};` +
    `--sbp-f-head-align:${format.headAlign ?? 'center'};`;
  const title = paintOf(format, 'parts', 'title');
  const sub = paintOf(format, 'parts', 'sub');
  const lineColor = (paint: SbpPaint) => (paint.color ? `color:${tint(paint.color)};` : '');
  const face = (paint: SbpPaint, bold = BOLD) =>
    `font-weight:${paint.bold ? bold : 400};font-style:${paint.italic ? 'italic' : 'normal'};`;
  return {
    mode: sheet ? 'sheet' : 'themed',
    classes,
    table,
    paper: sheet ? SHEET_PAPER : null,
    title: `${font}${titleFont}${lineColor(title)}${face(title, TITLE_BOLD)}`,
    sub: `${font}${subFont}${lineColor(sub)}${face(sub)}`,
    showSub: format.showSub !== false,
    stickyTotal: format.stickyTotal !== false,
    head,
    labels,
    cells,
  };
}

// ---- which part a click picks

const text = (key: string, args?: Record<string, string | number>): SbpText => ({
  key: 'sbp.reports.format.target.' + key,
  args,
});

const part = (key: string, args?: Record<string, string | number>): SbpTarget => ({
  type: 'part',
  key,
  label: text(key, args),
});

function rowTargets(look: SbpLook, row: SbpLookRow): SbpTarget[] {
  const targets = [
    row.kind === 'grand'
      ? part('grand')
      : row.kind === 'group'
        ? part('group', { name: look.firstRowHead })
        : row.kind === 'nested'
          ? part('nested')
          : part('row'),
  ];
  if (row.miss) targets.push(part('miss'));
  if (row.kind !== 'grand') targets.push({ type: 'row', key: row.key, label: text('one_row', { name: row.name }) });
  return targets;
}

function measureTarget(look: SbpLook, value: number): SbpTarget {
  return { type: 'measure', key: look.keys[value], label: text('measure', { name: look.names[value] }) };
}

function kindTarget(look: SbpLook, value: number): SbpTarget {
  const kind = look.kinds[value];
  return { type: 'kind', key: kind, label: { key: 'sbp.reports.format.target.kind_' + kind } };
}

function groupTarget(look: SbpLook, key: string): SbpTarget {
  return { type: 'group', key, label: text('columns', { name: look.partLabels[key] ?? key }) };
}

function columnTargets(look: SbpLook, col: number): SbpTarget[] {
  if (!look.colCuts) return [];
  if (look.colTotals[col] === 'total') return [part('totalcol')];
  if (look.colTotals[col] === 'sub') return [part('subcol'), groupTarget(look, look.colParts[col][0])];
  return look.colParts[col]
    .slice()
    .reverse()
    .map((key) => groupTarget(look, key));
}

function labelColumnTarget(look: SbpLook, at: number): SbpTarget {
  const many = look.heads.length > 1;
  return {
    type: 'labelcol',
    key: String(at),
    label: many ? text('label_width_n', { n: at + 1 }) : text('label_width'),
  };
}

/** What a click on a cell of the head picks; `level` — the row of the head the cell stands in. */
export function headTargets(look: SbpLook, cell: SbpHeadCell, level: number): SbpTarget[] {
  if (cell.type === 'label') return [part('head'), part('label'), labelColumnTarget(look, cell.at)];
  if (cell.type === 'value') {
    const value = (cell.col - look.heads.length) % look.names.length;
    return [part('head2'), measureTarget(look, value), kindTarget(look, value), ...columnTargets(look, cell.at)];
  }
  if (look.colTotals[cell.at] === 'total') return [part('head'), part('totalcol')];
  if (look.colTotals[cell.at] === 'sub') {
    return [part('head'), part('subcol'), groupTarget(look, look.colParts[cell.at][0])];
  }
  return [part('head'), groupTarget(look, look.colParts[cell.at][level])];
}

/** What a click on a label of a row picks; `at` — the column of labels. */
export function labelTargets(look: SbpLook, row: SbpLookRow, at: number): SbpTarget[] {
  return [...rowTargets(look, row), part('label'), labelColumnTarget(look, row.top ? 0 : at)];
}

/** What a click on a number picks; `column` — the column of numbers. */
export function cellTargets(look: SbpLook, row: SbpLookRow, column: number): SbpTarget[] {
  const { col, value } = look.columns[column];
  return [measureTarget(look, value), kindTarget(look, value), ...columnTargets(look, col), ...rowTargets(look, row)];
}

/** What a click on the title or on the line under it picks. */
export function lineTargets(key: 'title' | 'sub'): SbpTarget[] {
  return [part(key)];
}

// ---- where the picked part is

/** Lines around what is picked: a row, a column, a whole cell; the colour of a cell stays in sight. */
export interface SbpMarks {
  title: boolean;
  sub: boolean;
  /** By the rows of the head, by its cells: "box", "col" or nothing. */
  head: string[][];
  rows: boolean[];
  /** By the columns of labels. */
  labels: boolean[];
  /** By the columns of numbers. */
  columns: boolean[];
}

export const NO_MARKS: SbpMarks = { title: false, sub: false, head: [], rows: [], labels: [], columns: [] };

/** Where the picked part is in the report on the screen. */
export function marksOf(look: SbpLook, target: SbpTarget | null): SbpMarks {
  if (!target) return NO_MARKS;
  const isPart = (key: string) => target.type === 'part' && target.key === key;
  const colHit = (col: number) =>
    isPart('totalcol')
      ? look.colTotals[col] === 'total'
      : isPart('subcol')
        ? look.colTotals[col] === 'sub'
        : target.type === 'group' && look.colParts[col].includes(target.key);
  const valueHit = (value: number) =>
    target.type === 'measure'
      ? look.keys[value] === target.key
      : target.type === 'kind' && look.kinds[value] === target.key;
  const labelHit = (at: number) => isPart('label') || (target.type === 'labelcol' && Number(target.key) === at);
  const rowHit = (row: SbpLookRow) =>
    target.type === 'row'
      ? row.key === target.key
      : target.type === 'part' && (target.key === rowPart(row) || (target.key === 'miss' && row.miss));
  const values = look.names.length;
  const head = look.head.map((cells, level) =>
    cells.map((cell) => {
      if (isPart('head')) return cell.type !== 'value' ? 'box' : '';
      if (isPart('head2')) return cell.type === 'value' ? 'box' : '';
      if (cell.type === 'label') return labelHit(cell.at) ? 'col' : '';
      if (cell.type === 'value') {
        return valueHit((cell.col - look.heads.length) % values) || colHit(cell.at) ? 'col' : '';
      }
      if (look.colTotals[cell.at] === 'total') return isPart('totalcol') ? 'col' : '';
      if (look.colTotals[cell.at] === 'sub') return colHit(cell.at) ? 'col' : '';
      const above = look.colParts[cell.at].slice(0, level + 1);
      return target.type === 'group' && above.includes(target.key) ? 'col' : '';
    }),
  );
  return {
    title: isPart('title'),
    sub: isPart('sub'),
    head,
    rows: look.rows.map(rowHit),
    labels: look.heads.map((_, at) => labelHit(at)),
    columns: look.columns.map((column) => valueHit(column.value) || colHit(column.col)),
  };
}
