import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { SbpLoad, SbpLoadsApiService, SbpSheetView } from '../sbp-loads.api';
import { aColumnsView, aLoad, byTestId, settle, textOf } from '../sbp-testing';
import { SbpHeaderTyped, SbpUploadHeaderComponent } from './upload-header.component';

const sheetView = (patch: Partial<SbpSheetView> = {}): SbpSheetView =>
  ({
    header: { firstCell: 'A5', firstRow: 5, lastRow: 8, firstColumn: 0 },
    guess: { firstCell: 'A5', firstRow: 5, lastRow: 8, firstColumn: 0 },
    lastRow: 41,
    dataRows: 32,
    grid: {
      letters: ['A', 'B'],
      rows: [{ rowNo: 5, kind: 'header', cells: ['TEST bank', 'TEST sum'] }],
      moreRows: 28,
      moreColumns: 0,
    },
    columns: [{ index: 1, letters: 'B', name: 'TEST sum', examples: ['2883248.7223734153', '26'], filled: 32 }],
    ...patch,
  }) as SbpSheetView;

const CUTS = [
  { firstRow: 10, lastRow: 21, title: ['2611'] },
  { firstRow: 23, lastRow: 41, title: ['4'] },
];

async function render(load: SbpLoad = aLoad({ sheetView: sheetView() }), cuts = CUTS) {
  const api = {
    columns: vi.fn(() => of(aColumnsView({ cuts, cut: cuts.length ? 1 : 0 }))),
    changeColumns: vi.fn(() => of(aColumnsView({ cuts, cut: 2 }))),
  };
  TestBed.configureTestingModule({
    imports: [SbpUploadHeaderComponent],
    providers: [{ provide: SbpLoadsApiService, useValue: api }],
  });
  const fixture = TestBed.createComponent(SbpUploadHeaderComponent);
  fixture.componentRef.setInput('load', load);
  const typed: SbpHeaderTyped[] = [];
  fixture.componentInstance.place.subscribe((place) => typed.push(place));
  await settle(fixture);
  return { fixture, api, typed };
}

describe('SbpUploadHeaderComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('puts the place of the header and the cut of the sheet in one row of fields', async () => {
    const { fixture } = await render();

    const row = byTestId(fixture, 'sbp-upload-place');
    const cell = byTestId(fixture, 'sbp-upload-first-cell') as HTMLInputElement;
    expect(cell.value).toBe('A5');
    expect(cell.closest('smt-control')).not.toBeNull();
    expect((byTestId(fixture, 'sbp-upload-last-row') as HTMLInputElement).value).toBe('8');
    expect(row?.querySelector('[data-testid="sbp-upload-apply"]')).not.toBeNull();
    expect(row?.querySelector('[data-testid="sbp-upload-cut"]')).not.toBeNull();
    expect(byTestId(fixture, 'sbp-upload-grid')).not.toBeNull();
  });

  it('shows the sheet only: no line about the rows of the data, no title of the sheet, no table of the columns', async () => {
    const { fixture } = await render();

    expect(byTestId(fixture, 'sbp-upload-data-info')).toBeNull();
    expect(byTestId(fixture, 'sbp-upload-grid-title')).toBeNull();
    expect(byTestId(fixture, 'sbp-upload-columns-title')).toBeNull();
    expect(byTestId(fixture, 'sbp-upload-columns')).toBeNull();
    expect(textOf(fixture.nativeElement as HTMLElement)).not.toContain('с данными');
  });

  it('shows no field of the cut for a sheet with no cuts', async () => {
    const { fixture } = await render(aLoad({ sheetView: sheetView() }), []);

    expect(byTestId(fixture, 'sbp-upload-cut')).toBeNull();
    expect(byTestId(fixture, 'sbp-upload-place')).not.toBeNull();
  });

  it('gives the wizard the place a person typed, and only when it differs from the saved one', async () => {
    const { fixture, typed } = await render();
    const apply = () => byTestId(fixture, 'sbp-upload-apply') as HTMLButtonElement;

    expect(apply().disabled).toBe(true);
    const cell = byTestId(fixture, 'sbp-upload-first-cell') as HTMLInputElement;
    cell.value = ' b6 ';
    cell.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
    expect(apply().disabled).toBe(false);
    apply().click();

    expect(typed).toEqual([{ firstCell: 'b6', lastRow: 8 }]);
  });

  it('asks for the header and reads no cuts while the sheet has no header', async () => {
    const { fixture, api } = await render(aLoad({ sheetView: sheetView({ header: null, guess: null }) }));

    expect(byTestId(fixture, 'sbp-upload-no-header')?.tagName).toBe('SMT-ALERT');
    expect(api.columns).not.toHaveBeenCalled();
    expect((byTestId(fixture, 'sbp-upload-first-cell') as HTMLInputElement).value).toBe('');
  });
});
