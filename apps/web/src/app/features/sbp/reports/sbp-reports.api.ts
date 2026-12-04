import { Injectable, inject } from '@angular/core';
import { Observable, map, switchMap } from 'rxjs';
import { KeysetPage } from '@core/models/common.models';
import { SbpHttp } from '../sbp-http';
import { SbpFormat } from './sbp-report-format';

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
  /** The rows show every row of the reference book of the rows, also the rows no file holds. */
  allRows?: boolean | null;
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
  /** What a format names the values with: by what a value is, in no language. */
  valueKeys?: string[] | null;
  kinds: SbpValueKind[];
  /** The earliest period of the entries in the report: "2026-01", else "2026-Q1", else "2026"; absent — none. */
  firstPeriod?: string | null;
  lastPeriod?: string | null;
  /** The line under the name of the report: its periods in words, and that it is a running total. */
  periodLine: string;
  /** The lines under it: for every cut a file of the report has more than one way to, the cut and the way taken. */
  pathLines: string[];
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
  /** What the report changes over the format of the organization; empty — nothing. */
  format?: SbpFormat | null;
  mine: boolean;
  shared: boolean;
  ownerName: string;
  revision: number;
}

/** A format that comes with the program: its name is in the dictionary, by the id. */
export interface SbpFormatPreset {
  id: string;
  format: SbpFormat;
}

/** A format the organization saved under a name. */
export interface SbpFormatSaved {
  id: string;
  name: string;
  format: SbpFormat;
}

/** The formats to choose from and the one in force for all the reports of the organization. */
export interface SbpFormatsView {
  /** The id of the format in force. */
  active: string;
  /** The revision of that choice: a new choice names it. */
  revision: number;
  /** The reader may choose the format in force and save formats. */
  canEdit: boolean;
  presets: SbpFormatPreset[];
  saved: SbpFormatSaved[];
}

const REPORTS = '/sbp/reports';
const FORMATS = `${REPORTS}/formats`;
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
    allRows: false,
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
    return this.api.post<SbpScreenView>(`${REPORTS}/view?lang=${encodeURIComponent(lang)}`, { spec }, QUIET);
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
      `${REPORTS}/cell/view?lang=${encodeURIComponent(lang)}`,
      { spec, rowKey, colKey, value },
      QUIET,
    );
  }

  /**
   * The table of the report the screen has just counted, as an Excel file. With `format` — the format the screen
   * shows the report in — the format is handed over first and the file is written in it; without — in the format of
   * the organization.
   */
  excel(token: string, name: string, format: SbpFormat | null = null): Observable<Blob> {
    if (!format) return this.api.getBlob(`${REPORTS}/excel`, { token, name }, QUIET);
    return this.api
      .post<{ token: string }>(`${REPORTS}/excel/format`, { format }, QUIET)
      .pipe(switchMap((kept) => this.api.getBlob(`${REPORTS}/excel`, { token, name, format: kept.token }, QUIET)));
  }

  /** The saved reports the reader may open, the newest first. */
  list(cursor?: string | null): Observable<KeysetPage<SbpReportItem>> {
    return this.api.get<KeysetPage<SbpReportItem>>(REPORTS, { limit: 100, cursor }, QUIET);
  }

  get(id: number): Observable<SbpSavedReport> {
    return this.api.get<SbpSavedReport>(`${REPORTS}/${id}`, undefined, QUIET);
  }

  /**
   * Saves a report under a name: a new one, or over the one the person has under that name. `format` — what the
   * report changes over the format of the organization; null — nothing.
   */
  save(name: string, spec: SbpReportSpec, format: SbpFormat | null = null): Observable<SbpSavedReport> {
    return this.api.post<SbpSavedReport>(REPORTS, { name, spec, format }, QUIET);
  }

  delete(id: number): Observable<void> {
    return this.api.delete<void>(`${REPORTS}/${id}`, QUIET);
  }

  /** The formats of reports and the one in force. */
  formats(): Observable<SbpFormatsView> {
    return this.api.get<SbpFormatsView>(FORMATS, undefined, QUIET).pipe(map(whole));
  }

  /** Saves a format of the organization under a name and puts it in force. */
  saveFormat(name: string, format: SbpFormat): Observable<SbpFormatsView> {
    return this.api.post<SbpFormatsView>(FORMATS, { name, format }, QUIET).pipe(map(whole));
  }

  /** Puts another format in force; `revision` — the revision of the choice the person saw. */
  chooseFormat(id: string, revision: number): Observable<SbpFormatsView> {
    return this.api.put<SbpFormatsView>(`${FORMATS}/active`, { id }, { ...QUIET, ifMatch: revision }).pipe(map(whole));
  }
}

/** The answer with nothing missing: the lists are there even when they are empty. */
function whole(view: SbpFormatsView): SbpFormatsView {
  return { ...view, presets: view.presets ?? [], saved: view.saved ?? [] };
}
