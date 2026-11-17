import {
  SbpFieldView,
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
    shortValues: ['Plan', 'Fact', 'Fact / Plan, %'],
    kinds: ['num', 'num', 'pct'],
    firstPeriod: '2026-01',
    lastPeriod: '2026-01',
    periodLine: 'January 2026',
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
