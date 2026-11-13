import { SbpHeaderPlace, SbpLoad, SbpSheetView } from '../sbp-loads.api';

/** The steps of the wizard: the file with its sheet, the place of the header, the columns, the check and loading. */
export type SbpUploadStep = 1 | 2 | 3 | 4;

export const SBP_UPLOAD_STEPS = ['file', 'header', 'columns', 'check'] as const;

/** The step of the check: the only one a load keeps once its rows are loaded. */
export const SBP_UPLOAD_CHECK: SbpUploadStep = 4;

/**
 * Whether a step can be opened. A load whose rows are loaded keeps only the check; a draft opens the header once a
 * sheet is chosen, and the columns and the check once the header is set.
 */
export function canOpenStep(load: SbpLoad | null, step: number): boolean {
  if (load?.status === 'loaded') return step === SBP_UPLOAD_CHECK;
  if (step === 1) return true;
  if (step === 2) return canOpenHeaderStep(load);
  return (step === 3 || step === SBP_UPLOAD_CHECK) && headerIsSet(load);
}

/**
 * Whether a person may open a load by its address: a loaded one is open to everyone who sees the list, a draft only
 * to those who may bring files.
 */
export function mayOpenLoad(load: SbpLoad, canEdit: boolean): boolean {
  return canEdit || load.status === 'loaded';
}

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
