import { Provider } from '@angular/core';
import { ComponentFixture } from '@angular/core/testing';
import { PermissionService } from '@core/services/permission.service';
import { SbpCheckView, SbpColumnsView, SbpLoad, SbpLoadCard, SbpLoadColumn, SbpLoadItem } from './sbp-loads.api';
import { SbpRef, SbpRefItem } from './sbp-refs.api';

/** What the specs of the screens of module sbp share: sample answers of the server and ways to look at a screen. */

/** A person who may do everything, or one who may only look. */
export function permissions(allowed: boolean): Provider {
  return {
    provide: PermissionService,
    useValue: {
      hasPermission: (_form: string, action: string) => allowed || action === 'view',
      canCreate: () => allowed,
      canView: () => true,
    },
  };
}

export function aRefItem(patch: Partial<SbpRefItem> = {}): SbpRefItem {
  return {
    id: 1,
    name: 'Bank',
    descr: 'TEST bank',
    rowCount: 32,
    modifiedAt: '2026-11-13T10:00:00Z',
    archived: false,
    ...patch,
  };
}

export function aRef(patch: Partial<SbpRef> = {}): SbpRef {
  return {
    id: 1,
    name: 'Bank',
    descr: 'TEST bank',
    codeLen: 10,
    codePad: false,
    nameLen: 200,
    lockVersion: 1,
    archived: false,
    rowCount: 2,
    modifiedAt: '2026-11-13T10:00:00Z',
    columns: [],
    usedBy: [],
    rolesOn: false,
    roles: [{ id: 1, name: '', main: true }],
    ...patch,
  };
}

export function aLoadItem(patch: Partial<SbpLoadItem> = {}): SbpLoadItem {
  return {
    id: 7,
    status: 'loaded',
    fileName: 'TEST-load.xlsx',
    sheet: 'Sheet1',
    modifiedAt: '2026-11-13T10:00:00Z',
    loadedAt: '2026-11-13T10:05:00Z',
    counts: { read: 10, loaded: 8, rejected: 2, totalState: 'ok', totalCols: 1, totalBad: 0 },
    keys: [{ bookId: 3, bookName: 'Programme', code: 'P-1', name: 'TEST programme' }],
    periodSource: 'load',
    formLoads: 1,
    ...patch,
  };
}

export function aLoad(patch: Partial<SbpLoad> = {}): SbpLoad {
  return {
    id: 7,
    revision: 3,
    status: 'draft',
    fileName: 'TEST-load.xlsx',
    fileSize: 1024,
    sheets: ['Sheet1', 'Sheet2'],
    sheet: 'Sheet1',
    sheetView: null,
    ...patch,
  };
}

export function aCard(patch: Partial<SbpLoadCard> = {}): SbpLoadCard {
  return {
    loadId: 7,
    revision: 3,
    fileName: 'TEST-load.xlsx',
    sheet: 'Sheet1',
    loadedAt: '2026-11-13T10:05:00Z',
    headerFirstCell: 'A1',
    headerLastRow: 1,
    columns: [{ letters: 'A', name: 'Bank', role: 'ref:1', bookName: 'Bank' }],
    keys: [{ bookId: 3, bookName: 'Programme', code: 'P-1', name: 'TEST programme' }],
    hints: [],
    books: [
      { id: 3, name: 'Programme' },
      { id: 4, name: 'District' },
    ],
    formLoads: 1,
    measures: [],
    measureOptions: [],
    ...patch,
  };
}

export function aLoadColumn(letters: string, role: string, patch: Partial<SbpLoadColumn> = {}): SbpLoadColumn {
  return {
    index: letters.charCodeAt(0) - 65,
    letters,
    fileName: 'Column ' + letters,
    name: 'Column ' + letters,
    examples: ['1', '2'],
    role,
    hidden: false,
    formula: null,
    note: null,
    formulaSheets: [],
    by: role.startsWith('ref:') ? 'code' : null,
    // A link of a new file loads the rows with an empty cell until a person says otherwise.
    req: role.startsWith('ref:') ? false : null,
    unit: 1,
    fb: '',
    fbAuto: false,
    sibling: null,
    junk: null,
    kind: null,
    measure: null,
    empty: role.startsWith('ref:') ? 'load' : null,
    fbBy: null,
    ...patch,
  };
}

export function aColumnsView(patch: Partial<SbpColumnsView> = {}): SbpColumnsView {
  return {
    loadId: 7,
    revision: 3,
    changed: false,
    columns: [aLoadColumn('A', 'ref:1'), aLoadColumn('B', 'num'), aLoadColumn('C', 'text', { hidden: true })],
    dataRows: 10,
    totals: [],
    cuts: [],
    cut: 0,
    empty: {},
    conflicts: [],
    books: [{ id: 1, name: 'Bank', mainRole: '', rolesOn: false, roles: [], family: [1], kinds: [] }],
    measures: [],
    measureOptions: [],
    ...patch,
  };
}

export function aCheckView(patch: Partial<SbpCheckView> = {}): SbpCheckView {
  return {
    loadId: 7,
    revision: 3,
    status: 'draft',
    fileName: 'TEST-load.xlsx',
    sheet: 'Sheet1',
    blocked: null,
    read: 10,
    loaded: 8,
    rejectedCount: 2,
    rejected: [
      {
        rowNo: 5,
        why: 'not_found',
        col: 'A',
        text: 'code 62 is not in the book',
        keys: [{ letters: 'A', value: '62' }],
      },
      {
        rowNo: 9,
        why: 'not_found',
        col: 'A',
        text: 'code 62 is not in the book',
        keys: [{ letters: 'A', value: '62' }],
      },
    ],
    links: [],
    problems: [],
    totals: [],
    calc: [],
    cuts: [],
    cut: 0,
    otherCutRows: 0,
    totalCheck: null,
    period: {
      options: [
        { source: 'load', name: null },
        { source: 'R', name: 'Contract date' },
      ],
      selected: 'load',
      byDefault: 'load',
    },
    conflicts: [],
    columnNames: {},
    ...patch,
  };
}

/** The element with the test id, or null. */
export function byTestId<T>(
  fixture: ComponentFixture<T>,
  id: string,
  root: ParentNode = fixture.nativeElement,
): HTMLElement | null {
  return root.querySelector<HTMLElement>(`[data-testid="${id}"]`);
}

/** Every element with the test id. */
export function allByTestId<T>(fixture: ComponentFixture<T>, id: string): HTMLElement[] {
  return [...(fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>(`[data-testid="${id}"]`)];
}

/** The text of an element as a person reads it. */
export function textOf(node: Element | null | undefined): string {
  return (node?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

/** Lets the answers of the stubs and the effects of the screen settle, then redraws. */
export async function settle<T>(fixture: ComponentFixture<T>): Promise<void> {
  fixture.detectChanges();
  await fixture.whenStable();
  fixture.detectChanges();
}
