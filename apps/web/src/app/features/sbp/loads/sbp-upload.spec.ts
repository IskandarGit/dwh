import { describe, expect, it } from 'vitest';
import { SbpHeaderPlace, SbpLoad, SbpSheetView } from '../sbp-loads.api';
import {
  canOpenHeaderStep,
  headerIsSet,
  headerMoved,
  lastRowOf,
  leftOfHeader,
  mayOpenLoad,
  placeChanged,
} from './sbp-upload';

const place = (firstCell: string, firstRow: number, lastRow: number, firstColumn: number): SbpHeaderPlace => ({
  firstCell,
  firstRow,
  lastRow,
  firstColumn,
});

const view = (header: SbpHeaderPlace | null, guess: SbpHeaderPlace | null): SbpSheetView => ({
  header,
  guess,
  lastRow: 7,
  dataRows: 3,
  grid: { letters: ['A', 'B'], rows: [], moreRows: 0, moreColumns: 0 },
  columns: [],
});

const load = (sheet: string | null, sheetView: SbpSheetView | null): SbpLoad => ({
  id: 1,
  revision: 1,
  status: 'draft',
  fileName: 'TEST.xlsx',
  fileSize: 10,
  sheets: ['TEST'],
  sheet,
  sheetView,
});

describe('sbp upload wizard', () => {
  it('knows whether the header was moved from where the program found it', () => {
    expect(headerMoved(view(place('A3', 3, 4, 0), place('A3', 3, 4, 0)))).toBe(false);
    expect(headerMoved(view(place('B3', 3, 4, 1), place('A3', 3, 4, 0)))).toBe(true);
    expect(headerMoved(view(place('A3', 3, 5, 0), place('A3', 3, 4, 0)))).toBe(true);
    expect(headerMoved(view(place('A3', 3, 4, 0), null))).toBe(false);
    expect(headerMoved(view(null, null))).toBe(false);
  });

  it('opens a loaded load to a person who may only look, and a draft only to one who may bring files', () => {
    const draft = load('TEST', null);
    const loaded: SbpLoad = { ...draft, status: 'loaded' };
    expect(mayOpenLoad(loaded, false)).toBe(true);
    expect(mayOpenLoad(draft, false)).toBe(false);
    expect(mayOpenLoad(draft, true)).toBe(true);
    expect(mayOpenLoad(loaded, true)).toBe(true);
  });

  it('opens the header step once a sheet is chosen, and the next one once the header is set', () => {
    expect(canOpenHeaderStep(null)).toBe(false);
    expect(canOpenHeaderStep(load(null, null))).toBe(false);
    expect(canOpenHeaderStep(load('TEST', view(null, null)))).toBe(true);
    expect(headerIsSet(load('TEST', view(null, null)))).toBe(false);
    expect(headerIsSet(load('TEST', view(place('A1', 1, 1, 0), null)))).toBe(true);
  });

  it('reads the last row as a whole number or nothing', () => {
    expect(lastRowOf(' 12 ')).toBe(12);
    expect(lastRowOf('')).toBeNull();
    expect(lastRowOf('1.5')).toBeNull();
    expect(lastRowOf('-3')).toBeNull();
    expect(lastRowOf('TEST')).toBeNull();
  });

  it('has something to apply only when the typed place differs from the saved one', () => {
    const saved = place('B3', 3, 4, 1);
    expect(placeChanged(saved, 'B3', '4')).toBe(false);
    expect(placeChanged(saved, ' b3 ', ' 4 ')).toBe(false);
    expect(placeChanged(saved, 'B3', '5')).toBe(true);
    expect(placeChanged(saved, 'C3', '4')).toBe(true);
    expect(placeChanged(saved, 'B3', '')).toBe(true);
    expect(placeChanged(null, '', '')).toBe(false);
    expect(placeChanged(null, 'A1', '')).toBe(true);
  });

  it('marks the columns to the left of the header', () => {
    const moved = view(place('B3', 3, 4, 1), null);
    expect(leftOfHeader(moved, 0)).toBe(true);
    expect(leftOfHeader(moved, 1)).toBe(false);
    expect(leftOfHeader(view(null, null), 0)).toBe(false);
  });
});
