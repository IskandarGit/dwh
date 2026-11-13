import { SbpHeaderPlace, SbpLoad, SbpSheetView } from '../sbp-loads.api';

/** The steps of the wizard that are built: the file with its sheet, the place of the header, the columns. */
export type SbpUploadStep = 1 | 2 | 3;

/** All the steps the wizard will have; the ones after {@link SBP_UPLOAD_BUILT} are shown but closed. */
export const SBP_UPLOAD_STEPS = ['file', 'header', 'columns', 'check'] as const;

export const SBP_UPLOAD_BUILT = 3;

/** Whether a person moved the header from where the program found it. */
export function headerMoved(view: SbpSheetView): boolean {
  const { header, guess } = view;
  if (!header || !guess) return false;
  return header.firstCell !== guess.firstCell || header.lastRow !== guess.lastRow;
}

/** The second step opens once a sheet is chosen. */
export function canOpenHeaderStep(load: SbpLoad | null): boolean {
  return !!load && !!load.sheet && !!load.sheetView;
}

/** The step after the header opens only with a header that is set. */
export function headerIsSet(load: SbpLoad | null): boolean {
  return !!load?.sheetView?.header;
}

/**
 * The last row of the header as a person typed it: a whole number, or null when the text is not one — the server
 * then says what is wrong in its own words.
 */
export function lastRowOf(text: string): number | null {
  const trimmed = text.trim();
  return /^\d{1,7}$/.test(trimmed) ? Number(trimmed) : null;
}

/** Whether the typed place differs from the saved one: only then is there anything to apply. */
export function placeChanged(header: SbpHeaderPlace | null, firstCell: string, lastRow: string): boolean {
  if (!header) return firstCell.trim() !== '' || lastRow.trim() !== '';
  return firstCell.trim().toUpperCase() !== header.firstCell || lastRowOf(lastRow) !== header.lastRow;
}

/** Whether a cell of the shown sheet lies to the left of the header: such columns do not go into the load. */
export function leftOfHeader(view: SbpSheetView, column: number): boolean {
  return !!view.header && column < view.header.firstColumn;
}
