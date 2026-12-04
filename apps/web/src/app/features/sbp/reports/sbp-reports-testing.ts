import { SbpFormat } from './sbp-report-format';
import {
  SbpFieldView,
  SbpFormatsView,
  SbpItemView,
  SbpReportSpec,
  SbpSavedReport,
  SbpScreenView,
  SbpSourceView,
  SbpTableView,
  emptySpec,
} from './sbp-reports.api';

/** What the specs of the "reports" screen share: sample answers of the server. */

/** The keys of a row are joined with this. */
export const SEP = '\u0001';

export function aField(patch: Partial<SbpFieldView> = {}): SbpFieldView {
  return { t: 'level', dim: '5', name: 'District', roleText: null, sub: false, id: false, on: [], ...patch };
}

export function anItem(patch: Partial<SbpItemView> = {}): SbpItemView {
  return {
    label: 'District',
    hint: '',
    roles: [],
    noPath: [],
    labels: [],
    codes: [],
    codesCut: false,
    id: false,
    files: [],
    ...patch,
  };
}

/** A report with a cut and the period on the rows and two measures with their ratio among the values. */
export function aSpec(patch: Partial<SbpReportSpec> = {}): SbpReportSpec {
  return {
    ...emptySpec(),
    rows: [{ t: 'level', dim: '5' }],
    cols: [{ t: 'period' }],
    values: [
      { t: 'measure', name: 'Plan', agg: 'sum', div: 1 },
      { t: 'measure', name: 'Fact', agg: 'sum', div: 1 },
      { t: 'ratio', a: 1, b: 0, pct: true },
    ],
    ...patch,
  };
}

/** What a format names the values of the sample table with. */
export const KEY_PLAN = 'm:Plan|sum|1';
export const KEY_FACT = 'm:Fact|sum|1';
export const KEY_RATIO = 'r:m:Fact|sum|1/m:Plan|sum|1|%';

/** A table of two rows by one month and the total: the plan, the fact and their ratio. */
export function aTable(patch: Partial<SbpTableView> = {}): SbpTableView {
  return {
    error: null,
    rowHead: 'District',
    rowHeads: ['District'],
    lines: [
      {
        key: '__total',
        kind: 'total',
        labels: ['Total'],
        miss: false,
        cells: [
          [300, 150, 50],
          [300, 150, 50],
        ],
      },
      {
        key: '01',
        kind: 'row',
        labels: ['North'],
        miss: false,
        cells: [
          [100, 0, 0],
          [100, 0, 0],
        ],
      },
      {
        key: '__unset',
        kind: 'row',
        labels: ['(not set)'],
        miss: true,
        cells: [
          [200, 150, 75],
          [200, 150, 75],
        ],
      },
    ],
    cols: [
      { key: '2026-01', label: 'January 2026', labels: ['January 2026'], sub: false },
      { key: '__total', label: 'Total', labels: [], sub: false },
    ],
    values: ['Plan', 'Fact', 'Fact / Plan, %'],
    valueKeys: [KEY_PLAN, KEY_FACT, KEY_RATIO],
    shortValues: ['Plan', 'Fact', 'Fact / Plan, %'],
    kinds: ['num', 'num', 'pct'],
    firstPeriod: '2026-01',
    lastPeriod: '2026-01',
    periodLine: 'January 2026',
    pathLines: [],
    warnings: [],
    usedFileRows: 12,
    loadedFileRows: 20,
    ...patch,
  };
}

export function aSource(patch: Partial<SbpSourceView> = {}): SbpSourceView {
  return {
    loadId: 7,
    revision: 3,
    file: 'TEST-fact.xlsx',
    sheet: 'Sheet1',
    cut: 0,
    inReport: true,
    grey: false,
    reasons: [],
    used: 12,
    skipped: 0,
    dataRows: 40,
    dims: [
      {
        dim: '5',
        name: 'District',
        role: false,
        state: 'column',
        paths: [],
        chosen: 'E',
        text: 'from column E',
        bookId: 5,
        constCode: null,
        constLabel: null,
        auto: null,
        declined: false,
        fits: [],
        fallback: null,
      },
    ],
    period: {
      options: [
        { value: 'J', text: 'date of column J' },
        { value: 'load', text: 'day of loading' },
      ],
      selected: 'J',
      inFile: 'January 2026',
    },
    shadow: null,
    measures: ['Fact — column Y'],
    totalState: 'ok',
    totalCols: 2,
    totalBad: 0,
    rejected: 0,
    ...patch,
  };
}

export function aScreen(patch: Partial<SbpScreenView> = {}): SbpScreenView {
  return {
    token: 'token-1',
    spec: aSpec(),
    hasLoads: true,
    fields: [
      aField(),
      aField({ t: 'period', dim: null, name: 'Period' }),
      aField({ t: 'measure', dim: null, name: 'Plan' }),
      aField({ t: 'measure', dim: null, name: 'Fact' }),
    ],
    shelves: {
      rows: [anItem()],
      cols: [anItem({ label: 'Period', hint: 'by months' })],
      values: [anItem({ label: 'Plan' }), anItem({ label: 'Fact' }), anItem({ label: 'Fact / Plan, %' })],
      filters: [],
    },
    table: aTable(),
    sources: { files: 1, newest: '2026-11-14T10:00:00Z', list: [aSource()] },
    ...patch,
  };
}

export function aSaved(patch: Partial<SbpSavedReport> = {}): SbpSavedReport {
  return {
    id: 3,
    name: 'By districts',
    spec: aSpec(),
    mine: true,
    shared: false,
    ownerName: 'TEST author',
    revision: 0,
    ...patch,
  };
}

/** The colours of the sample formats: of a format they are data, as the organization chooses them. */
const HUES = {
  title: '#111827',
  muted: '#667085',
  headFill: '#EEF2F7',
  ink: '#1F2A37',
  grand: '#DCE6F5',
  group: '#F3F6FA',
  miss: '#8A5A00',
  total: '#F8FAFC',
  blue: '#DAE3F3',
  red: '#C00000',
  grid: '#E3E7ED',
  separator: '#C5CCD6',
  zero: '#A3ABB8',
  negative: '#C0392B',
};

/** The standard format, as the program lists it. */
export function aStandard(): SbpFormat {
  return {
    font: 'std',
    size: 13,
    titleSize: 19,
    rowH: 30,
    grid: 'rows',
    gridColor: HUES.grid,
    sepColor: HUES.separator,
    align: 'right',
    headAlign: 'center',
    dec: 'auto',
    upper: false,
    wrap: true,
    showSub: true,
    stickyTotal: true,
    zeroColor: HUES.zero,
    negColor: HUES.negative,
    repeat: false,
    wrapLabels: false,
    parts: {
      title: { bold: true, color: HUES.title },
      sub: { color: HUES.muted },
      head: { fill: HUES.headFill, color: HUES.ink, bold: true },
      head2: { fill: HUES.headFill, color: HUES.ink, bold: true },
      grand: { fill: HUES.grand, bold: true },
      group: { fill: HUES.group, bold: true },
      nested: {},
      row: {},
      miss: { color: HUES.miss, italic: true },
      label: {},
      totalcol: { fill: HUES.total, bold: true },
      subcol: { fill: HUES.total, bold: true },
    },
    kinds: { num: {}, cnt: {}, pct: {}, ratio: {} },
    measures: {},
    groups: {},
    rows: {},
    labelW: {},
  };
}

/** A format with a colour of its own: lines around every cell, numbers in the centre, a blue total. */
export function aSheetFormat(): SbpFormat {
  const format = aStandard();
  return {
    ...format,
    font: 'calibri',
    size: 15,
    rowH: 32,
    grid: 'full',
    align: 'center',
    dec: '0',
    repeat: true,
    parts: { ...format.parts, grand: { fill: HUES.blue, bold: true }, head: { color: HUES.red, bold: true } },
    kinds: { ...format.kinds, pct: { dec: 0 } },
  };
}

/** The formats to choose from: two of the program and one the organization saved; the standard one is in force. */
export function aFormats(patch: Partial<SbpFormatsView> = {}): SbpFormatsView {
  return {
    active: 'std',
    revision: 0,
    canEdit: true,
    presets: [
      { id: 'std', format: aStandard() },
      { id: 'sb', format: aSheetFormat() },
    ],
    saved: [{ id: 'u:7', name: 'TEST look', format: { ...aStandard(), size: 16 } }],
    ...patch,
  };
}
