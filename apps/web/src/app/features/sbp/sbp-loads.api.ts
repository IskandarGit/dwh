import { Injectable, inject } from '@angular/core';
import { Observable, map, tap } from 'rxjs';
import { KeysetPage } from '@core/models/common.models';
import { SbpHttp } from './sbp-http';

/** `draft` — the file is brought, the rows are not loaded yet; `loaded` — they are. */
export type SbpLoadStatus = 'draft' | 'loaded';

/** How the sums of the rows stand against the total of the file. */
export type SbpTotalState = 'none' | 'empty' | 'ok' | 'bad';

/** The counts of the rows of a loaded load, as they stand against the reference books now. */
export interface SbpLoadCounts {
  read: number;
  loaded: number;
  rejected: number;
  totalState: SbpTotalState;
  /** How many numbers of the total are compared, and how many of them differ. */
  totalCols: number;
  totalBad: number;
}

/**
 * What the whole file of a load belongs to in one reference book: the file has no column for the book, yet all its
 * rows are of one row of it.
 */
export interface SbpLoadKey {
  bookId: number;
  bookName: string;
  code: string;
  /** The full name of the row; empty — the book has no row with this code any more. */
  name: string;
  /** Where the program found the key (see `SbpKeyWhere`); absent — a person set it. */
  auto?: string[] | null;
}

/** `replace` — the file takes the place of an older load; `period` — it is a new period of it. */
export type SbpOriginKind = 'replace' | 'period';

/** The load a file is brought for. */
export interface SbpLoadOrigin {
  id: number;
  kind: SbpOriginKind;
  fileName: string;
  sheet?: string | null;
}

/** A load of a data file in the list. */
export interface SbpLoadItem {
  id: number;
  status: SbpLoadStatus;
  fileName: string;
  sheet: string | null;
  modifiedAt: string;
  /** When the rows were loaded; absent — not yet. */
  loadedAt?: string | null;
  /** Absent — the rows are not loaded yet. */
  counts?: SbpLoadCounts | null;
  keys?: SbpLoadKey[];
  /** The load the file is brought for, while its rows are not loaded. */
  origin?: SbpLoadOrigin | null;
  /** Where the period comes from: "header", "load" or the letters of a date column. */
  periodSource?: string | null;
  /** The name of that date column. */
  periodName?: string | null;
  /** How many loads the form of this one has. */
  formLoads?: number;
}

/** A row of a reference book that fits a load by the name of its file, of its sheet, by its header or above it. */
export interface SbpKeyCandidate {
  bookId: number;
  code: string;
  name: string;
  /** "file", "sheet", "floor" or "above:<cell>". */
  where: string[];
}

/** A loaded column on the card of a load; `bookName` and `roleName` — of a link. */
export interface SbpCardColumn {
  letters: string;
  name: string;
  role: string;
  bookName?: string | null;
  roleName?: string | null;
}

/**
 * A measure of a sheet: its loaded columns of numbers, or of numbers of documents, whose header names one measure.
 */
export interface SbpMeasureLine {
  /** The letters of the first of these columns: a change of the measure names the line by them. */
  letters: string;
  /** The measure the header names. */
  header: string;
  /** The measure the columns count in: the one of the header until a person chooses another. */
  name: string;
  /** It counts the different numbers of documents, not a sum of numbers. */
  id: boolean;
  columns: number;
  /** No other loaded file has this measure, though they have measures of this kind. */
  alone: boolean;
}

/** A measure a column may count in; `id` — it counts the different numbers of documents. */
export interface SbpMeasureOption {
  name: string;
  id: boolean;
}

/** The card of a loaded load: what it holds and what the whole file belongs to. */
export interface SbpLoadCard {
  loadId: number;
  /** The revision of the load: a change of it is made from it (If-Match). */
  revision: number;
  fileName: string;
  sheet: string | null;
  loadedAt?: string | null;
  headerFirstCell?: string | null;
  headerLastRow?: number | null;
  columns: SbpCardColumn[];
  keys: SbpLoadKey[];
  /** The books a row of which fits the load while it has no key there: one row — set by itself later; more — choose. */
  hints: { bookId: number; bookName: string; candidates: SbpKeyCandidate[] }[];
  /** The books a key may be set in. */
  books: { id: number; name: string }[];
  formLoads: number;
  /** The measures of the load, in the order of its columns. */
  measures: SbpMeasureLine[];
  /** The measures a column may count in: of the other loaded files and of the header of this load. */
  measureOptions: SbpMeasureOption[];
}

/** A row of a reference book to choose as a key. */
export interface SbpKeyOption {
  code: string;
  name: string;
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
  /** The revision of the load: a change of it is made from it (If-Match). */
  revision: number;
  status: SbpLoadStatus;
  fileName: string;
  fileSize: number;
  sheets: string[];
  /** The load the file is brought for: to take its place or as its new period. */
  origin?: SbpLoadOrigin | null;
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
  /** A link by code: the key of the kind of code of the book the values are written in; null — its own code. */
  kind: string | null;
  /** A number or a number of a document: the measure a person chose; null — the one the header names. */
  measure: string | null;
  /** A text: a person marked the column as a field of reports. */
  inReports?: boolean | null;
  /**
   * A link: what becomes of a row with an empty cell — it is loaded with an empty value, it is not loaded, or the
   * value is taken from the spare column `fb`. Null — a column kept before this choice was there: `req` and `fb`
   * say the same (see `emptyModeOf`).
   */
  empty?: SbpEmptyMode | null;
  /** A link with a spare column: the field of the book its value is looked for by; null — by any. */
  fbBy?: string | null;
}

/** What becomes of a row with an empty cell of a link. */
export type SbpEmptyMode = 'load' | 'skip' | 'spare';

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

/** A book a column may point at, with the names already given to its fields of reports. */
export interface SbpBookOption {
  id: number;
  name: string;
  /** The name of the field of reports the book is when a person gives it no other. */
  mainRole: string;
  rolesOn: boolean;
  /** The other names given to fields of the book and of the books of its family. */
  roles: { id: number; name: string }[];
  family: number[];
  /** The other kinds of code of the book; none — the book has its own code only. */
  kinds: { key: string; name: string }[];
}

export interface SbpColumnsView {
  loadId: number;
  /** The revision of the load: a change of it is made from it (If-Match). */
  revision: number;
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
  /** The measures of the sheet, in the order of its columns. */
  measures: SbpMeasureLine[];
  /** The measures a column may count in: of the loaded files and of the header of this sheet. */
  measureOptions: SbpMeasureOption[];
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
  /** The key of a kind of code of the book; an empty text — the own code of the book. */
  kind?: string;
  /** A measure of the files the column counts in; an empty text — the one its header names. */
  measure?: string;
  /** A link: the name of the field of reports the column is; an empty text — as its book is named. */
  field?: string;
  /** A text: the column is a field of reports — its values go as the rows of a report. */
  inReports?: boolean;
  /** A link: what becomes of a row with an empty cell. */
  empty?: SbpEmptyMode;
  /** A link with a spare column: "code", "name", "any" or "kind:" and the key of a kind of code of the book. */
  fbBy?: string;
}

/** A link of a file further on from the book of a column: the link columns walked and the name of the field. */
export interface SbpLinkLine {
  hops: string[];
  name: string;
}

/** A column of a loaded file that points at a book: the field it is and its links further on. */
export interface SbpLinkColumn {
  letters: string;
  name: string;
  bookId: number;
  field: string;
  links: SbpLinkLine[];
}

/** A book on the page of links: its link columns and the names already given to its fields. */
export interface SbpLinkBook {
  id: number;
  name: string;
  fieldName: string;
  names: string[];
  links: { key: string; name: string; target: number }[];
}

/** A field of reports a file has, with the ways the file reaches it. */
export interface SbpLinkField {
  name: string;
  book: string;
  ways: string[];
}

/** The links of a loaded file to the reference books. */
export interface SbpLinksView {
  loadId: number;
  revision: number;
  fileName: string;
  sheet: string;
  /** How many loaded files of the same form take the links with this one. */
  forms: number;
  columns: SbpLinkColumn[];
  /** The text columns of the file: a person marks the ones that are fields of reports. */
  texts: SbpLinkText[];
  books: SbpLinkBook[];
  fields: SbpLinkField[];
}

/** A text column of a loaded file and whether it is a field of reports. */
export interface SbpLinkText {
  letters: string;
  name: string;
  inReports: boolean;
}

/**
 * A column as a person left it on the page of links: a link — the name of its field and its links further on; a
 * text column — only whether it is a field of reports.
 */
export interface SbpLinkColumnEdit {
  letters: string;
  field?: string;
  links?: SbpLinkLine[];
  inReports?: boolean;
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
  /** The letters of the spare column the value stands in; nothing — in the column of the link itself. */
  via?: string | null;
}

/** A number column: what all the rows of data of the file sum to and what the loaded ones do. */
export interface SbpCheckSum {
  col: string;
  name: string;
  /** The sum over all the rows of data, loaded and not, as the file writes the numbers. */
  sum: number;
  /** The sum over the rows that are loaded. */
  loaded: number;
}

/** A field of reports some of the loaded rows have no value for: reports show them in the row "(empty)". */
export interface SbpEmptyField {
  name: string;
  rows: number;
}

/** A link column some of whose values are not in its book. */
export interface SbpCheckLink {
  col: string;
  name: string;
  by: 'code' | 'name';
  /** A link by another kind of code: the name of the kind; null — by the own code of the book. */
  kindName: string | null;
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
  /** The revision of the load: a change of it is made from it (If-Match). */
  revision: number;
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
  /** The fields of reports some loaded rows have no value for, in the order of their columns. */
  emptyFields?: SbpEmptyField[];
  /** In how many loaded rows a value came from a spare column. */
  spareRows?: number;
  /** The number columns: the sum of all the rows of data of the file and of the rows that are loaded. */
  sums?: SbpCheckSum[];
}

const LOADS = '/sbp/loads';
const LIST_LIMIT = 1000;

/**
 * The data load API of module sbp. Errors are shown by the screen, next to what caused them.
 *
 * A change of a load is made from the revision the load was last read at: every answer about a load carries its
 * revision, the service keeps the newest one per load and names it in `If-Match`. When somebody else changed the
 * load since, the server refuses the change (409) and the screen shows the refusal.
 */
@Injectable({ providedIn: 'root' })
export class SbpLoadsApiService {
  private readonly api = inject(SbpHttp);

  private readonly revisions = new Map<number, number>();

  /** The loads, the newest first, in one page. */
  list(): Observable<SbpLoadItem[]> {
    return this.api
      .get<KeysetPage<SbpLoadItem>>(LOADS, { limit: LIST_LIMIT }, { notifyError: false })
      .pipe(map((page) => page.items));
  }

  get(id: number): Observable<SbpLoad> {
    return this.api.get<SbpLoad>(`${LOADS}/${id}`, undefined, { notifyError: false }).pipe(this.seen(id));
  }

  /**
   * Brings a file: the server keeps it as it came and starts a load with it. With `origin` the file is brought for a
   * loaded load — to take its place or as its new period.
   */
  create(file: File, origin?: { id: number; kind: SbpOriginKind } | null): Observable<SbpLoad> {
    const form = new FormData();
    form.append('file', file);
    if (origin) form.append(origin.kind === 'replace' ? 'replaceOf' : 'periodOf', String(origin.id));
    return this.api
      .post<SbpLoad>(LOADS, form, { notifyError: false })
      .pipe(tap((load) => this.revisions.set(load.id, load.revision)));
  }

  /** The card of a loaded load. */
  card(id: number): Observable<SbpLoadCard> {
    return this.api.get<SbpLoadCard>(`${LOADS}/${id}/card`, undefined, { notifyError: false }).pipe(this.seen(id));
  }

  /** The first rows of a book to choose a key from. */
  keyOptions(id: number, bookId: number): Observable<SbpKeyOption[]> {
    return this.api
      .get<{ rows: SbpKeyOption[] }>(`${LOADS}/${id}/keys/${bookId}/options`, undefined, { notifyError: false })
      .pipe(map((page) => page.rows));
  }

  /** Says that the whole file belongs to the row of the book with this code. */
  setKey(id: number, bookId: number, code: string): Observable<SbpLoadCard> {
    return this.api.put<SbpLoadCard>(`${LOADS}/${id}/keys/${bookId}`, { code }, this.from(id)).pipe(this.seen(id));
  }

  /**
   * Says in which measure the column with these letters, and the columns of the load that count with it, count in
   * reports: a measure of the files, or (an empty text) the one the header names.
   */
  setMeasure(id: number, letters: string, measure: string): Observable<SbpLoadCard> {
    return this.api.put<SbpLoadCard>(`${LOADS}/${id}/measure`, { letters, measure }, this.from(id)).pipe(this.seen(id));
  }

  /** Takes the key of a book away; the program does not set it by itself again. */
  clearKey(id: number, bookId: number): Observable<SbpLoadCard> {
    return this.api.delete<SbpLoadCard>(`${LOADS}/${id}/keys/${bookId}`, this.from(id)).pipe(this.seen(id));
  }

  chooseSheet(id: number, sheet: string): Observable<SbpLoad> {
    return this.api.put<SbpLoad>(`${LOADS}/${id}/sheet`, { sheet }, this.from(id)).pipe(this.seen(id));
  }

  setHeader(id: number, firstCell: string, lastRow: number | null): Observable<SbpLoad> {
    return this.api.put<SbpLoad>(`${LOADS}/${id}/header`, { firstCell, lastRow }, this.from(id)).pipe(this.seen(id));
  }

  /** What every column of the chosen sheet holds: as a person left it, or as the program guesses. */
  columns(id: number): Observable<SbpColumnsView> {
    return this.api
      .get<SbpColumnsView>(`${LOADS}/${id}/columns`, undefined, { notifyError: false })
      .pipe(this.seen(id));
  }

  changeColumns(id: number, columns: SbpColumnChange[], cut?: number): Observable<SbpColumnsView> {
    return this.api.put<SbpColumnsView>(`${LOADS}/${id}/columns`, { columns, cut }, this.from(id)).pipe(this.seen(id));
  }

  /** The links of a loaded file to the reference books. */
  links(id: number): Observable<SbpLinksView> {
    return this.api.get<SbpLinksView>(`${LOADS}/${id}/links`, undefined, { notifyError: false }).pipe(this.seen(id));
  }

  /** Keeps the names of the fields and the links further on, for every loaded file of the form. */
  setLinks(id: number, columns: SbpLinkColumnEdit[]): Observable<SbpLinksView> {
    return this.api.put<SbpLinksView>(`${LOADS}/${id}/links`, { columns }, this.from(id)).pipe(this.seen(id));
  }

  /** Forgets what a person changed: back to the guess of the program. */
  resetColumns(id: number): Observable<SbpColumnsView> {
    return this.api.delete<SbpColumnsView>(`${LOADS}/${id}/columns`, this.from(id)).pipe(this.seen(id));
  }

  /** The check of the rows; `all` — with every row that is not loaded, not the first ones only. */
  check(id: number, lang: string, all = false): Observable<SbpCheckView> {
    return this.api
      .get<SbpCheckView>(`${LOADS}/${id}/check`, { lang, all }, { notifyError: false })
      .pipe(this.seen(id));
  }

  setPeriod(id: number, source: string, lang: string): Observable<SbpCheckView> {
    return this.api
      .put<SbpCheckView>(`${LOADS}/${id}/period?lang=${encodeURIComponent(lang)}`, { source }, this.from(id))
      .pipe(this.seen(id));
  }

  /** Loads the rows: after that the load cannot be set up anew. */
  loadRows(id: number, lang: string): Observable<SbpCheckView> {
    return this.api
      .post<SbpCheckView>(`${LOADS}/${id}/load?lang=${encodeURIComponent(lang)}`, {}, this.from(id))
      .pipe(this.seen(id));
  }

  /** The rows that are not loaded as an Excel file. */
  rejected(id: number, lang: string): Observable<Blob> {
    return this.api.getBlob(`${LOADS}/${id}/rejected`, { lang }, { notifyError: false });
  }

  delete(id: number): Observable<void> {
    return this.api.delete<void>(`${LOADS}/${id}`, { notifyError: false });
  }

  /**
   * Takes the revision a load was read at by another screen: a report shows its loads without reading each of them
   * here, and a change of a load made from the report is made from the revision the report was counted at.
   */
  readAt(id: number, revision: number | null): void {
    if (revision !== null) this.revisions.set(id, revision);
  }

  /** Remembers the revision an answer about a load carries. */
  private seen<T extends { revision: number }>(id: number): (source: Observable<T>) => Observable<T> {
    return tap((answer) => this.revisions.set(id, answer.revision));
  }

  /** The options of a change of a load: no common error toast, and the revision the load was last read at. */
  private from(id: number): { notifyError: false; ifMatch: number | null } {
    return { notifyError: false, ifMatch: this.revisions.get(id) ?? null };
  }
}
