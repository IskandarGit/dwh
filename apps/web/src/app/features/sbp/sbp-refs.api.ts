import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';
import { ApiService } from '@core/services/api.service';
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
  private readonly api = inject(ApiService);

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

  updateRow(refId: number, rowId: number, request: SbpRowRequest): Observable<SbpRow> {
    return this.api.put<SbpRow>(`${REFS}/${refId}/rows/${rowId}`, request, { notifyError: false });
  }

  deleteRow(refId: number, rowId: number): Observable<void> {
    return this.api.delete<void>(`${REFS}/${refId}/rows/${rowId}`, { notifyError: false });
  }
}
