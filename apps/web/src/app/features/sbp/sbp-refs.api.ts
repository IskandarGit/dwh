import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';
import { SbpHttp } from './sbp-http';
import { KeysetPage } from '@core/models/common.models';

/** What a column of a reference book holds. */
/**
 * What a column of a reference book holds. `code` is another kind of code: the code — or the codes, through a
 * semicolon — the row goes by in another coding; a column of a data file may be looked up by it. `composite` is a
 * text the program builds of other columns of the row a person picked and keeps in the row.
 */
export type SbpColType = 'text' | 'number' | 'date' | 'bool' | 'choice' | 'ref' | 'code' | 'composite';

export const SBP_COL_TYPES: readonly SbpColType[] = [
  'text',
  'number',
  'date',
  'bool',
  'choice',
  'code',
  'composite',
  'ref',
];

/** A reference book in the list. */
export interface SbpRefItem {
  id: number;
  name: string;
  descr: string;
  rowCount: number;
  modifiedAt: string;
  archived: boolean;
}

export interface SbpColumn {
  id: number;
  name: string;
  type: SbpColType;
  textLen: number | null;
  targetRefId: number | null;
  choices: string[];
  required: boolean;
  hidden: boolean;
  /** Some row holds a value in the column: its kind may not change. */
  hasData: boolean;
  /** What a composite column is built of, in order: `code`, `name` or the id of a column of the book. */
  parts: string[];
}

export interface SbpRefUsage {
  refId: number;
  refName: string;
  columnName: string;
}

/** One reference book with its columns, the hidden ones too. */
export interface SbpRef {
  id: number;
  name: string;
  descr: string;
  codeLen: number;
  codePad: boolean;
  nameLen: number;
  lockVersion: number;
  archived: boolean;
  rowCount: number;
  modifiedAt: string;
  columns: SbpColumn[];
  usedBy: SbpRefUsage[];
  /** Whether the notion of a role is switched on for the book. */
  rolesOn: boolean;
  /** The roles of the book; the first one is the main role (id 0, its name may be empty). */
  roles: SbpRole[];
}

export interface SbpRole {
  id: number;
  name: string;
  main: boolean;
}

/** A column of a sheet of an Excel file: its index, its header and the first values under it. */
export interface SbpSheetColumn {
  index: number;
  name: string;
  samples: string[];
}

/** What a sheet holds, before anything is loaded. */
export interface SbpSheetPreview {
  sheets: string[];
  sheet: string;
  headerRow: number;
  columns: SbpSheetColumn[];
  rowCount: number;
}

/** Where the values of a load come from, as the server takes it. */
export interface SbpSheetMapping {
  sheet: string;
  /** The sheet column of the codes; null — the sheet has none, the program numbers the rows itself. */
  codeColumn: number | null;
  /** The sheet column of the names; null — the sheet has none, a row goes by the composite column of the book. */
  nameColumn: number | null;
  /** Pairs "own column id:sheet column index" through a comma. */
  columns: string;
  /** Indexes of the sheet columns that become new text columns, through a comma. */
  newColumns: string;
}

/** A reason a row of a sheet was refused: the key of its text and the values of the placeholders. */
export interface SbpRefusedReason {
  field: string;
  messageKey: string;
  params: Record<string, string | number>;
}

export interface SbpRefusedRow {
  rowNo: number;
  reasons: SbpRefusedReason[];
}

/** The outcome of loading a sheet: `refused` lists the first refused rows, `refusedCount` counts them all. */
export interface SbpSheetImport {
  sheet: string;
  added: number;
  refusedCount: number;
  refused: SbpRefusedRow[];
  ref: SbpRef;
}

/** A column as the screen sends it: without `id` it is a new one. */
export interface SbpColumnRequest {
  id?: number | null;
  name: string;
  type: SbpColType | '';
  textLen?: number | null;
  targetRefId?: number | null;
  choices?: string[];
  required: boolean;
  hidden: boolean;
  /** The word the request names a new column by, so a composite column of the same request can list it as a part. */
  key?: string;
  /** The parts of a composite column, in order: `code`, `name`, the id of a saved column or the `key` of a new one. */
  parts?: string[];
}

/** An added role as the settings window sends it: without `id` it is a new one. */
export interface SbpRoleRequest {
  id?: number | null;
  name: string;
}

/**
 * The roles of a book as its settings window sends them, with the rest of the book: the switch, the name of the
 * main role and the added roles — one that is left out is removed.
 */
export interface SbpRolesRequest {
  enabled: boolean;
  mainName: string;
  added: SbpRoleRequest[];
}

export interface SbpRefRequest {
  name: string;
  descr: string;
  codeLen: number | null;
  codePad: boolean;
  nameLen: number | null;
  lockVersion?: number;
  columns: SbpColumnRequest[];
  /** Left out — the roles stay as they are. */
  roles?: SbpRolesRequest;
}

/** A value of an own column: text, number or yes/no. */
export type SbpCellValue = string | number | boolean | null;

export interface SbpRow {
  id: number;
  /** The revision of the row: a change of it is made from it (If-Match). */
  revision: number;
  code: string;
  name: string;
  /** Values of the own columns by column id; a composite column holds the text the program built. */
  vals: Record<string, SbpCellValue>;
  /** For the columns that point at another book: column id -> the name of the row behind the code. */
  labels: Record<string, string>;
}

export interface SbpRowRequest {
  code: string;
  name: string;
  vals: Record<string, SbpCellValue>;
}

/** A book of a pair offered for a merge: `lockVersion` is the revision the merge is made from. */
export interface SbpMergeBook {
  id: number;
  name: string;
  rows: number;
  lockVersion: number;
}

/** What a merge brings when the book `keepId` stays. */
export interface SbpMergeDirection {
  keepId: number;
  paired: number;
  carried: number;
  blocked: number;
  nameDiffs: number;
}

/** Two books that seem to list the same things under different codes. */
export interface SbpMergePair {
  a: SbpMergeBook;
  b: SbpMergeBook;
  /** "link" — their rows are brought together by a link column; "name" — by name. */
  how: 'link' | 'name';
  /** Only the names of the books are alike: a hint. */
  byNameOnly: boolean;
  keepA: SbpMergeDirection;
  keepB: SbpMergeDirection;
  /** The book that loses the least when it stays. */
  recommendedKeepId: number;
}

/** A row of the absorbed book in a list of the preview; `why` — why it cannot be carried over. */
export interface SbpMergeRow {
  code: string;
  name: string;
  why: 'code_taken' | 'code_too_long' | 'name_too_long' | 'ambiguous' | null;
}

export interface SbpMergeNameDiff {
  absorbedCode: string;
  absorbedName: string;
  keptCode: string;
  keptName: string;
}

/** What points at the book taken away and is turned to the book that stays. */
export interface SbpMergeUsage {
  loads: number;
  memos: number;
  keys: number;
  reports: number;
  bookColumns: string[];
}

/** What a merge would do; the lists hold the first rows, the counts tell them all. */
export interface SbpMergePreview {
  keep: SbpMergeBook;
  absorb: SbpMergeBook;
  how: 'link' | 'name';
  /** False — some rows can neither be paired nor carried: they are listed in `blocked`. */
  possible: boolean;
  paired: number;
  keptWithCode: number;
  keptWithout: number;
  carriedCount: number;
  carried: SbpMergeRow[];
  blockedCount: number;
  blocked: SbpMergeRow[];
  nameDiffCount: number;
  nameDiffs: SbpMergeNameDiff[];
  columns: { name: string; action: 'same' | 'added'; diffs: number }[];
  roles: { name: string; merged: boolean }[];
  mainRole: string;
  absorbedMainRole: string;
  mainRolesDiffer: boolean;
  usage: SbpMergeUsage;
}

export interface SbpMergeRequest {
  keepId: number;
  absorbId: number;
  keepVersion: number;
  absorbVersion: number;
  /** What the codes of the absorbed book are called in the kept one. */
  kindName: string;
  /** The name of the book after the merge. */
  name: string;
}

/** What a merge did, with the book that stays as it is now. */
export interface SbpMergeResult {
  ref: SbpRef;
  paired: number;
  carried: number;
  columnsAdded: number;
  columnsHidden: number;
  rolesMoved: number;
  rolesMerged: number;
  usage: SbpMergeUsage;
}

const REFS = '/sbp/refs';
const MERGE = '/sbp/ref-merge';
const LIST_LIMIT = 1000;

/** The reference book API of module sbp. Errors are shown by the screen, next to what caused them. */
@Injectable({ providedIn: 'root' })
export class SbpRefsApiService {
  private readonly api = inject(SbpHttp);

  /** Every book in use (or archived): the list comes in one page, a department has tens of books. */
  list(archived = false): Observable<SbpRefItem[]> {
    return this.api
      .get<KeysetPage<SbpRefItem>>(REFS, { archived, limit: LIST_LIMIT }, { notifyError: false })
      .pipe(map((page) => page.items));
  }

  get(id: number): Observable<SbpRef> {
    return this.api.get<SbpRef>(`${REFS}/${id}`, undefined, { notifyError: false });
  }

  create(request: SbpRefRequest): Observable<SbpRef> {
    return this.api.post<SbpRef>(REFS, request, { notifyError: false });
  }

  /** Replaces the name, the columns and — when sent — the roles of a book, all or nothing. */
  update(id: number, request: SbpRefRequest): Observable<SbpRef> {
    return this.api.put<SbpRef>(`${REFS}/${id}`, request, { notifyError: false });
  }

  archive(id: number): Observable<void> {
    return this.api.post<void>(`${REFS}/${id}/archive`, undefined, { notifyError: false });
  }

  restore(id: number): Observable<SbpRef> {
    return this.api.post<SbpRef>(`${REFS}/${id}/restore`, undefined, { notifyError: false });
  }

  rows(refId: number, q: string, limit: number, cursor?: string | null): Observable<KeysetPage<SbpRow>> {
    return this.api.get<KeysetPage<SbpRow>>(`${REFS}/${refId}/rows`, { q, limit, cursor }, { notifyError: false });
  }

  createRow(refId: number, request: SbpRowRequest): Observable<SbpRow> {
    return this.api.post<SbpRow>(`${REFS}/${refId}/rows`, request, { notifyError: false });
  }

  /** Replaces a row from the revision it was read at; a row somebody else changed since is refused (409). */
  updateRow(refId: number, rowId: number, request: SbpRowRequest, revision: number | null): Observable<SbpRow> {
    return this.api.put<SbpRow>(`${REFS}/${refId}/rows/${rowId}`, request, { notifyError: false, ifMatch: revision });
  }

  deleteRow(refId: number, rowId: number): Observable<void> {
    return this.api.delete<void>(`${REFS}/${refId}/rows/${rowId}`, { notifyError: false });
  }

  /** The pairs of books that seem to be one thing in two codings. */
  mergePairs(): Observable<SbpMergePair[]> {
    return this.api
      .get<KeysetPage<SbpMergePair>>(`${MERGE}/pairs`, undefined, { notifyError: false })
      .pipe(map((page) => page.items));
  }

  /** What taking one book into another would do; nothing is changed. */
  mergePreview(keepId: number, absorbId: number): Observable<SbpMergePreview> {
    return this.api.post<SbpMergePreview>(`${MERGE}/preview`, { keepId, absorbId }, { notifyError: false });
  }

  /** Takes one book into another, all or nothing. */
  merge(request: SbpMergeRequest): Observable<SbpMergeResult> {
    return this.api.post<SbpMergeResult>(`${MERGE}/apply`, request, { notifyError: false });
  }

  /** Looks into a sheet of the file (the first one when `sheet` is empty); nothing is loaded. */
  previewSheet(refId: number, file: File, sheet: string): Observable<SbpSheetPreview> {
    const form = new FormData();
    form.append('file', file);
    if (sheet) form.append('sheet', sheet);
    return this.api.post<SbpSheetPreview>(`${REFS}/${refId}/import/preview`, form, { notifyError: false });
  }

  importSheet(refId: number, file: File, mapping: SbpSheetMapping): Observable<SbpSheetImport> {
    const form = new FormData();
    form.append('file', file);
    form.append('sheet', mapping.sheet);
    if (mapping.codeColumn !== null) form.append('codeColumn', String(mapping.codeColumn));
    if (mapping.nameColumn !== null) form.append('nameColumn', String(mapping.nameColumn));
    form.append('columns', mapping.columns);
    form.append('newColumns', mapping.newColumns);
    return this.api.post<SbpSheetImport>(`${REFS}/${refId}/import`, form, { notifyError: false });
  }
}
