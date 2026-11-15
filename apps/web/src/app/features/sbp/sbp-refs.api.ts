import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';
import { SbpHttp } from './sbp-http';
import { KeysetPage } from '@core/models/common.models';

/** What a column of a reference book holds. */
export type SbpColType = 'text' | 'number' | 'date' | 'bool' | 'choice' | 'ref';

export const SBP_COL_TYPES: readonly SbpColType[] = ['text', 'number', 'date', 'bool', 'choice', 'ref'];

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
  codeColumn: number;
  nameColumn: number;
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
}

export interface SbpRefRequest {
  name: string;
  descr: string;
  codeLen: number | null;
  codePad: boolean;
  nameLen: number | null;
  lockVersion?: number;
  columns: SbpColumnRequest[];
}

/** A value of an own column: text, number or yes/no. */
export type SbpCellValue = string | number | boolean | null;

export interface SbpRow {
  id: number;
  /** The revision of the row: a change of it is made from it (If-Match). */
  revision: number;
  code: string;
  name: string;
  /** Values of the own columns by column id. */
  vals: Record<string, SbpCellValue>;
  /** For the columns that point at another book: column id -> the name of the row behind the code. */
  labels: Record<string, string>;
}

export interface SbpRowRequest {
  code: string;
  name: string;
  vals: Record<string, SbpCellValue>;
}

const REFS = '/sbp/refs';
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

  addRole(refId: number, name: string): Observable<SbpRef> {
    return this.api.post<SbpRef>(`${REFS}/${refId}/roles`, { name }, { notifyError: false });
  }

  /** Role 0 is the main one: its name may be empty. The change is made from the revision of the book. */
  renameRole(refId: number, roleId: number, name: string, revision: number): Observable<SbpRef> {
    return this.api.put<SbpRef>(
      `${REFS}/${refId}/roles/${roleId}`,
      { name },
      { notifyError: false, ifMatch: revision },
    );
  }

  deleteRole(refId: number, roleId: number): Observable<SbpRef> {
    return this.api.delete<SbpRef>(`${REFS}/${refId}/roles/${roleId}`, { notifyError: false });
  }

  /** Switches the roles of a book on or off, from the revision of the book. */
  setRolesOn(refId: number, enabled: boolean, revision: number): Observable<SbpRef> {
    return this.api.put<SbpRef>(`${REFS}/${refId}/roles`, { enabled }, { notifyError: false, ifMatch: revision });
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
    form.append('codeColumn', String(mapping.codeColumn));
    form.append('nameColumn', String(mapping.nameColumn));
    form.append('columns', mapping.columns);
    form.append('newColumns', mapping.newColumns);
    return this.api.post<SbpSheetImport>(`${REFS}/${refId}/import`, form, { notifyError: false });
  }
}
