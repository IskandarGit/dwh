import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';
import { KeysetPage } from '@core/models/common.models';
import { ApiService } from '@core/services/api.service';

/** `draft` — the file is brought, the rows are not loaded yet; `loaded` — they are. */
export type SbpLoadStatus = 'draft' | 'loaded';

/** A load of a data file in the list. */
export interface SbpLoadItem {
  id: number;
  status: SbpLoadStatus;
  fileName: string;
  sheet: string | null;
  modifiedAt: string;
}

/** The place of a header in the terms of Excel. */
export interface SbpHeaderPlace {
  /** The first cell, "B3". */
  firstCell: string;
  firstRow: number;
  lastRow: number;
  /** The index of the first column, from 0. */
  firstColumn: number;
}

/** A row above the header (`skip`), a row of the header, or a row under it. */
export type SbpGridRowKind = 'skip' | 'header' | 'data';

export interface SbpGridRow {
  rowNo: number;
  kind: SbpGridRowKind;
  cells: string[];
}

/** The top of a sheet as the screen shows it. */
export interface SbpGrid {
  letters: string[];
  rows: SbpGridRow[];
  /** How many rows of the sheet lie below the shown ones. */
  moreRows: number;
  /** How many columns of the sheet lie to the right of the shown ones. */
  moreColumns: number;
}

/** A column of the sheet from the header on. */
export interface SbpSheetColumn {
  index: number;
  letters: string;
  /** Its name by the header; empty — the header has no text for it, but the rows hold values. */
  name: string;
  examples: string[];
  /** How many rows under the header hold a value in it. */
  filled: number;
}

export interface SbpSheetView {
  /** Null — not set: the program found no header and a person set none. */
  header: SbpHeaderPlace | null;
  /** Where the program finds the header itself; null — it finds none. */
  guess: SbpHeaderPlace | null;
  lastRow: number;
  dataRows: number;
  grid: SbpGrid;
  columns: SbpSheetColumn[];
}

/** A load with its file and, when a sheet is chosen, the sheet. */
export interface SbpLoad {
  id: number;
  status: SbpLoadStatus;
  fileName: string;
  fileSize: number;
  sheets: string[];
  sheet: string | null;
  sheetView: SbpSheetView | null;
}

/** A value the file works out itself: the sum of `cols`, or `a` divided by `b`. */
export interface SbpColumnFormula {
  kind: 'sum' | 'ratio';
  cols: string[];
  a: string | null;
  b: string | null;
  /** A ratio shown in percent. */
  pct: boolean;
  /** In how many rows the numbers agree, and in how many they were compared. */
  ok: number;
  rows: number;
}

/** Why the program decided so; the screen shows it in the reader's language. */
export interface SbpColumnNote {
  code: 'free_text' | 'key_exists' | 'unfound' | 'sibling' | 'no_name';
  args: Record<string, string | number>;
}

/** A column of a load on the step "what every column holds". */
export interface SbpLoadColumn {
  index: number;
  letters: string;
  /** Its name by the header of the file. */
  fileName: string;
  /** Its name in reports. */
  name: string;
  examples: string[];
  /** "num", "date", "id", "text", "calc", "ref:<book>" or "ref:<book>:<role>". */
  role: string;
  /** Not loaded. */
  hidden: boolean;
  formula: SbpColumnFormula | null;
  note: SbpColumnNote | null;
  /** The sheets the formulas of the column take their numbers from, when that made it a text. */
  formulaSheets: string[];
  by: 'code' | 'name' | null;
  req: boolean | null;
  unit: number;
  /** The letters of the column an empty cell is taken from; empty — none. */
  fb: string;
  fbAuto: boolean;
  sibling: SbpColumnNote | null;
  junk: SbpColumnNote | null;
}

/** A row of totals: its number in Excel and why it is one. */
export interface SbpTotalRow {
  rowNo: number;
  why: { kind: 'word' | 'above' | 'below'; word: string; from: number; to: number; nested: boolean };
}

/** A cut of the sheet: the same totals laid out once more. `firstRow` 0 — it has no rows to load. */
export interface SbpCut {
  firstRow: number;
  lastRow: number;
  title: string[];
}

/** A book a column may point at, with the roles of its family. */
export interface SbpBookOption {
  id: number;
  name: string;
  mainRole: string;
  rolesOn: boolean;
  roles: { id: number; name: string }[];
  family: number[];
}

export interface SbpColumnsView {
  loadId: number;
  /** A person changed the guess of the program. */
  changed: boolean;
  columns: SbpLoadColumn[];
  dataRows: number;
  totals: SbpTotalRow[];
  cuts: SbpCut[];
  /** The cut that is loaded, from 1; 0 — the sheet has no cuts. */
  cut: number;
  /** For a link column, by its letters: how many of the rows that are loaded have an empty cell in it. */
  empty: Record<string, number>;
  /** Columns that point at one book, or at books of one family, with no role. */
  conflicts: { books: number[]; letters: string[] }[];
  books: SbpBookOption[];
}

/** What a person changed in a column; a field left out stays as it is. */
export interface SbpColumnChange {
  letters: string;
  name?: string;
  role?: string;
  hidden?: boolean;
  by?: 'code' | 'name';
  req?: boolean;
  fb?: string;
  unit?: number;
}

/** Why a row is not loaded. */
export type SbpRejectWhy = 'empty_key' | 'not_found' | 'not_number' | 'not_date' | 'no_period';

/** A row that is not loaded: the reason in words and the cells the row is told apart by. */
export interface SbpRejectedRow {
  rowNo: number;
  why: SbpRejectWhy;
  col: string;
  text: string;
  keys: { letters: string; value: string | null }[];
}

/** A value of a link column that is not in its book, and in how many rows it stands. */
export interface SbpMissingCode {
  code: string;
  rows: number;
  lostZero: boolean;
}

/** A link column some of whose values are not in its book. */
export interface SbpCheckLink {
  col: string;
  name: string;
  by: 'code' | 'name';
  bookId: number | null;
  bookName: string | null;
  found: number;
  byName: number;
  empty: number;
  /** How many different values are not in the book, and in how many rows they stand. */
  missingCount: number;
  missingRows: number;
  /** Not one value is in the book, in many rows: the column is most likely not a link. */
  noneFound: boolean;
  /** The first of those values, the most frequent first. */
  missing: SbpMissingCode[];
}

/** Rows that are not loaded for one reason in one column. */
export interface SbpCheckProblem {
  why: SbpRejectWhy;
  col: string;
  name: string;
  /** The letters of the spare column of a link; empty — none. */
  fb: string;
  rows: number;
  /** The numbers of the first of those rows. */
  rowNos: number[];
}

/** A number column against the total of the file. */
export interface SbpTotalCol {
  col: string;
  file: number;
  sum: number;
  loaded: number;
  rejected: number;
  ok: boolean;
}

/** A way to tell the period: "header", "load" or the letters of a date column with its name. */
export interface SbpPeriodOption {
  source: string;
  name: string | null;
}

/** The check of the rows of a load: what is loaded, what is not and why. */
export interface SbpCheckView {
  loadId: number;
  status: SbpLoadStatus;
  fileName: string;
  sheet: string | null;
  /** Why there is nothing to load; null — there is. */
  blocked: 'all_hidden' | 'all_calc' | null;
  read: number;
  loaded: number;
  rejectedCount: number;
  /** The first rows that are not loaded, or all of them when asked. */
  rejected: SbpRejectedRow[];
  links: SbpCheckLink[];
  problems: SbpCheckProblem[];
  totals: SbpTotalRow[];
  calc: { letters: string; name: string; formula: SbpColumnFormula | null }[];
  cuts: SbpCut[];
  cut: number;
  otherCutRows: number;
  totalCheck: { rowNo: number; cols: SbpTotalCol[]; bad: number } | null;
  period: { options: SbpPeriodOption[]; selected: string; byDefault: string };
  conflicts: { books: number[]; letters: string[] }[];
  /** The names of the columns that are loaded, by their letters. */
  columnNames: Record<string, string>;
}

const LOADS = '/sbp/loads';
const LIST_LIMIT = 1000;

/** The data load API of module sbp. Errors are shown by the screen, next to what caused them. */
@Injectable({ providedIn: 'root' })
export class SbpLoadsApiService {
  private readonly api = inject(ApiService);

  /** The loads, the newest first, in one page. */
  list(): Observable<SbpLoadItem[]> {
    return this.api
      .get<KeysetPage<SbpLoadItem>>(LOADS, { limit: LIST_LIMIT }, { notifyError: false })
      .pipe(map((page) => page.items));
  }

  get(id: number): Observable<SbpLoad> {
    return this.api.get<SbpLoad>(`${LOADS}/${id}`, undefined, { notifyError: false });
  }

  /** Brings a file: the server keeps it as it came and starts a load with it. */
  create(file: File): Observable<SbpLoad> {
    const form = new FormData();
    form.append('file', file);
    return this.api.post<SbpLoad>(LOADS, form, { notifyError: false });
  }

  chooseSheet(id: number, sheet: string): Observable<SbpLoad> {
    return this.api.put<SbpLoad>(`${LOADS}/${id}/sheet`, { sheet }, { notifyError: false });
  }

  setHeader(id: number, firstCell: string, lastRow: number | null): Observable<SbpLoad> {
    return this.api.put<SbpLoad>(`${LOADS}/${id}/header`, { firstCell, lastRow }, { notifyError: false });
  }

  /** What every column of the chosen sheet holds: as a person left it, or as the program guesses. */
  columns(id: number): Observable<SbpColumnsView> {
    return this.api.get<SbpColumnsView>(`${LOADS}/${id}/columns`, undefined, { notifyError: false });
  }

  changeColumns(id: number, columns: SbpColumnChange[], cut?: number): Observable<SbpColumnsView> {
    return this.api.put<SbpColumnsView>(`${LOADS}/${id}/columns`, { columns, cut }, { notifyError: false });
  }

  /** Forgets what a person changed: back to the guess of the program. */
  resetColumns(id: number): Observable<SbpColumnsView> {
    return this.api.delete<SbpColumnsView>(`${LOADS}/${id}/columns`, { notifyError: false });
  }

  /** The check of the rows; `all` — with every row that is not loaded, not the first ones only. */
  check(id: number, lang: string, all = false): Observable<SbpCheckView> {
    return this.api.get<SbpCheckView>(`${LOADS}/${id}/check`, { lang, all }, { notifyError: false });
  }

  setPeriod(id: number, source: string, lang: string): Observable<SbpCheckView> {
    return this.api.put<SbpCheckView>(
      `${LOADS}/${id}/period?lang=${encodeURIComponent(lang)}`,
      { source },
      { notifyError: false },
    );
  }

  /** Loads the rows: after that the load cannot be set up anew. */
  loadRows(id: number, lang: string): Observable<SbpCheckView> {
    return this.api.post<SbpCheckView>(
      `${LOADS}/${id}/load?lang=${encodeURIComponent(lang)}`,
      {},
      { notifyError: false },
    );
  }

  /** The rows that are not loaded as an Excel file. */
  rejected(id: number, lang: string): Observable<Blob> {
    return this.api.getBlob(`${LOADS}/${id}/rejected`, { lang }, { notifyError: false });
  }

  delete(id: number): Observable<void> {
    return this.api.delete<void>(`${LOADS}/${id}`, { notifyError: false });
  }
}
