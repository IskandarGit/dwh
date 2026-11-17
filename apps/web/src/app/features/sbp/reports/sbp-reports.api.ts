import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { KeysetPage } from '@core/models/common.models';
import { SbpHttp } from '../sbp-http';

/** A shelf of a report. */
export type SbpShelf = 'rows' | 'cols' | 'values' | 'filters';

/** The step of the period: by months, quarters, years, or a running total by months. */
export type SbpPeriodKind = 'month' | 'quarter' | 'year' | 'ytd';

/** How a measure is counted. */
export type SbpAgg = 'sum' | 'count' | 'avg' | 'max' | 'min' | 'uniq';

/** A field on "rows" or "columns": a cut (`dim` — its key, a book or "book:role") or the period. */
export interface SbpSpecField {
  t: 'level' | 'period';
  dim?: string | null;
}

/**
 * A value of a report: a measure by its name in the headers, a count over a cut, or the ratio of two other values
 * by their places (`a` divided by `b`).
 */
export interface SbpSpecValue {
  t: 'measure' | 'level' | 'ratio';
  name?: string | null;
  agg?: SbpAgg | null;
  div?: number | null;
  dim?: string | null;
  a?: number | null;
  b?: number | null;
  pct?: boolean | null;
}

/** A filter: the codes of a cut that stay (none — all), or the months "yyyy-mm" from and to. */
export interface SbpSpecFilter {
  t: 'level' | 'period';
  dim?: string | null;
  codes?: string[] | null;
  from?: string | null;
  to?: string | null;
}

/** How a cut is signed and ordered, and the path chosen for a load that has several. */
export interface SbpSpecLevel {
  labels?: string[] | null;
  sort?: string | null;
  byLabel?: boolean | null;
  paths?: Record<string, string> | null;
}

/** A report as a person lays it out. */
export interface SbpReportSpec {
  rows: SbpSpecField[];
  cols: SbpSpecField[];
  values: SbpSpecValue[];
  filters: SbpSpecFilter[];
  levels: Record<string, SbpSpecLevel>;
  periodKind: SbpPeriodKind;
  subRows: boolean;
  subCols: boolean;
}

export interface SbpOption {
  value: string;
  text: string;
}

/** A field a report may take; `sub` — one more role of the book of the field above. */
export interface SbpFieldView {
  t: 'level' | 'period' | 'measure';
  dim?: string | null;
  name: string;
  roleText?: string | null;
  sub: boolean;
  /** A measure that is a number of a document: its different values are counted. */
  id: boolean;
  on: SbpShelf[];
}

/** A field on a shelf, with what its setting needs. */
export interface SbpItemView {
  label: string;
  hint: string;
  roles: SbpOption[];
  noPath: string[];
  labels: SbpOption[];
  codes: SbpOption[];
  codesCut: boolean;
  id: boolean;
  files: string[];
}

export interface SbpShelves {
  rows: SbpItemView[];
  cols: SbpItemView[];
  values: SbpItemView[];
  filters: SbpItemView[];
}

/** A row of the table: the grand total, a row, or the subtotal of the first cut. */
export interface SbpLine {
  key: string;
  kind: 'total' | 'row' | 'sub';
  labels: string[];
  miss: boolean;
  /** By the columns of the table, by the values of the report; null — nothing to show. */
  cells: (number | null)[][];
}

export interface SbpCol {
  key: string;
  /** The labels of its cuts, through a dot. */
  label: string;
  /** The labels of its cuts, one for a cut; the total of the first cut has that cut alone, the total has none. */
  labels: string[];
  sub: boolean;
}

/** The kind of a value: a number, a count, a ratio in percent, a ratio without percent. */
export type SbpValueKind = 'num' | 'cnt' | 'pct' | 'ratio';

export interface SbpTableView {
  /** Why there is no table: "no_loads", "no_values", "no_axes"; absent — there is one. */
  error?: string | null;
  rowHead: string;
  /** The names of the fields of the rows, one for a field. */
  rowHeads: string[];
  lines: SbpLine[];
  cols: SbpCol[];
  values: string[];
  shortValues: string[];
  kinds: SbpValueKind[];
  /** The earliest period of the entries in the report: "2026-01", else "2026-Q1", else "2026"; absent — none. */
  firstPeriod?: string | null;
  lastPeriod?: string | null;
  /** The line under the name of the report: its periods in words, and that it is a running total. */
  periodLine: string;
  warnings: string[];
  usedFileRows: number;
  loadedFileRows: number;
}

export interface SbpPathOption {
  key: string;
  text: string;
}

/** How a load reaches a cut of the report. */
export interface SbpDimLine {
  dim: string;
  name: string;
  /** The cut is a role added to its book: what the whole file belongs to cannot be set for it. */
  role: boolean;
  /** "column" — by a column or a link; "const" — the whole file belongs to one row; "none" — no way. */
  state: 'column' | 'const' | 'none';
  paths: SbpPathOption[];
  chosen?: string | null;
  text?: string | null;
  bookId: number;
  constCode?: string | null;
  constLabel?: string | null;
  /** Where the program found the row (see `SbpKeyWhere`); absent — a person set it. */
  auto?: string[] | null;
  declined: boolean;
  fits: { code: string; name: string }[];
  fallback?: string | null;
}

export interface SbpPeriodLine {
  options: SbpOption[];
  selected: string;
  inFile: string;
}

/** A load under the table: how it took part in the report. */
export interface SbpSourceView {
  loadId: number;
  /** The revision of the load: a change of its period or of its key from the report names it. */
  revision: number;
  file: string;
  sheet: string;
  cut: number;
  inReport: boolean;
  grey: boolean;
  reasons: string[];
  used: number;
  skipped: number;
  dataRows: number;
  dims: SbpDimLine[];
  period?: SbpPeriodLine | null;
  shadow?: string | null;
  measures: string[];
  totalState: 'none' | 'empty' | 'ok' | 'bad';
  totalCols: number;
  totalBad: number;
  rejected: number;
}

export interface SbpSourcesView {
  files: number;
  newest?: string | null;
  list: SbpSourceView[];
}

/** Everything the screen shows for a report as it is laid out now. */
export interface SbpScreenView {
  /** Names the counted report for a while: its table is downloaded by it. */
  token: string;
  spec: SbpReportSpec;
  hasLoads: boolean;
  fields: SbpFieldView[];
  shelves: SbpShelves;
  table: SbpTableView;
  sources: SbpSourcesView;
}

export interface SbpExplainRow {
  file: string;
  sheet: string;
  rowNo: number;
  col: string;
  value?: number | null;
  text?: string | null;
}

export interface SbpExplainPart {
  name: string;
  n: number;
  rows: SbpExplainRow[];
}

/** What a cell of the table is made of. */
export interface SbpExplainView {
  value: string;
  parts: SbpExplainPart[];
}

/** A saved report in the list. */
export interface SbpReportItem {
  id: number;
  name: string;
  mine: boolean;
  shared: boolean;
  ownerName: string;
  modifiedAt: string;
}

/** A saved report with its layout. */
export interface SbpSavedReport {
  id: number;
  name: string;
  spec: SbpReportSpec;
  mine: boolean;
  shared: boolean;
  ownerName: string;
  revision: number;
}

const REPORTS = '/sbp/reports';
const QUIET = { notifyError: false };

/** A report with nothing on its shelves. */
export function emptySpec(): SbpReportSpec {
  return {
    rows: [],
    cols: [],
    values: [],
    filters: [],
    levels: {},
    periodKind: 'month',
    subRows: true,
    subCols: true,
  };
}

/** The address a saved report is shared by: the sharing window of the platform adds "/sharing" to it. */
export function sharingPath(id: number): string {
  return `${REPORTS}/${id}`;
}

/** The reports of module sbp: counting a report as it is laid out, and the reports a person saved. */
@Injectable({ providedIn: 'root' })
export class SbpReportsApiService {
  private readonly api = inject(SbpHttp);

  /** Counts a report: the fields, the shelves, the table and where its data is from. */
  screen(spec: SbpReportSpec, lang: string): Observable<SbpScreenView> {
    return this.api.post<SbpScreenView>(`${REPORTS}/screen?lang=${encodeURIComponent(lang)}`, { spec }, QUIET);
  }

  /** What a value of a cell is made of. */
  explain(
    spec: SbpReportSpec,
    rowKey: string,
    colKey: string,
    value: number,
    lang: string,
  ): Observable<SbpExplainView> {
    return this.api.post<SbpExplainView>(
      `${REPORTS}/explain?lang=${encodeURIComponent(lang)}`,
      { spec, rowKey, colKey, value },
      QUIET,
    );
  }

  /** The table of the report the screen has just counted, as an Excel file. */
  excel(token: string, name: string): Observable<Blob> {
    return this.api.getBlob(`${REPORTS}/excel`, { token, name }, QUIET);
  }

  /** The saved reports the reader may open, the newest first. */
  list(cursor?: string | null): Observable<KeysetPage<SbpReportItem>> {
    return this.api.get<KeysetPage<SbpReportItem>>(REPORTS, { limit: 100, cursor }, QUIET);
  }

  get(id: number): Observable<SbpSavedReport> {
    return this.api.get<SbpSavedReport>(`${REPORTS}/${id}`, undefined, QUIET);
  }

  /** Saves a report under a name: a new one, or over the one the person has under that name. */
  save(name: string, spec: SbpReportSpec): Observable<SbpSavedReport> {
    return this.api.post<SbpSavedReport>(REPORTS, { name, spec }, QUIET);
  }

  delete(id: number): Observable<void> {
    return this.api.delete<void>(`${REPORTS}/${id}`, QUIET);
  }
}
