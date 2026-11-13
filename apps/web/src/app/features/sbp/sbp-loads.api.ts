import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';
import { KeysetPage } from '@core/models/common.models';
import { ApiService } from '@core/services/api.service';

/** A load of a data file in the list. `draft` — the file is brought, the rows are not loaded yet. */
export interface SbpLoadItem {
  id: number;
  status: 'draft';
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
  status: 'draft';
  fileName: string;
  fileSize: number;
  sheets: string[];
  sheet: string | null;
  sheetView: SbpSheetView | null;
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

  delete(id: number): Observable<void> {
    return this.api.delete<void>(`${LOADS}/${id}`, { notifyError: false });
  }
}
