import { ProblemDetail } from '@core/models/common.models';
import { SbpCellValue, SbpColType, SbpColumn, SbpRef, SbpRefRequest, SbpRow } from '../sbp-refs.api';

/** A column while a person edits it: lengths and list values are still the text typed. */
export interface SbpColumnDraft {
  id: number | null;
  name: string;
  type: SbpColType;
  textLen: string;
  targetRefId: number | null;
  choices: string;
  required: boolean;
  hidden: boolean;
  /** Some row holds a value: the kind of the column is locked. */
  hasData: boolean;
}

/** A reference book while a person edits it. */
export interface SbpStructureDraft {
  name: string;
  descr: string;
  codeLen: string;
  codePad: boolean;
  nameLen: string;
  columns: SbpColumnDraft[];
}

/** A row being added (`rowId` null) or changed, with what the server said about the last save. */
export interface SbpRowEdit {
  rowId: number | null;
  code: string;
  name: string;
  vals: Record<string, SbpCellValue>;
  errors: string[];
  fields: Set<string>;
}

/** A line shown above the table after an action. */
export interface SbpNotice {
  tone: 'success' | 'warning' | 'danger' | 'info';
  text: string;
}

/** A question asked before something that is not undone with one click. */
export interface SbpQuestion {
  text: string;
  confirmKey: string;
  run: () => void;
}

/** A row of another book offered in the select of a link column. */
export interface SbpLinkOption {
  code: string;
  name: string;
}

/** The row as it is edited: an existing one, or an empty new one. */
export function rowEditOf(row: SbpRow | null): SbpRowEdit {
  return {
    rowId: row?.id ?? null,
    code: row?.code ?? '',
    name: row?.name ?? '',
    vals: { ...(row?.vals ?? {}) },
    errors: [],
    fields: new Set(),
  };
}

/** What is sent to save the row: an unticked box is "no"; an empty cell of another kind is not sent. */
export function rowRequest(
  edit: SbpRowEdit,
  columns: SbpColumn[],
): { code: string; name: string; vals: Record<string, SbpCellValue> } {
  const vals: Record<string, SbpCellValue> = {};
  for (const column of columns) {
    const value = edit.vals[String(column.id)];
    vals[String(column.id)] = column.type === 'bool' ? value === true : (value ?? null);
  }
  return { code: edit.code, name: edit.name, vals };
}

export function emptyStructureDraft(): SbpStructureDraft {
  return { name: '', descr: '', codeLen: '10', codePad: false, nameLen: '200', columns: [] };
}

export function newColumnDraft(): SbpColumnDraft {
  return {
    id: null,
    name: '',
    type: 'text',
    textLen: '100',
    targetRefId: null,
    choices: '',
    required: false,
    hidden: false,
    hasData: false,
  };
}

export function structureDraftOf(ref: SbpRef): SbpStructureDraft {
  return {
    name: ref.name,
    descr: ref.descr,
    codeLen: String(ref.codeLen),
    codePad: ref.codePad,
    nameLen: String(ref.nameLen),
    columns: ref.columns.map((c) => ({
      id: c.id,
      name: c.name,
      type: c.type,
      textLen: c.textLen === null ? '' : String(c.textLen),
      targetRefId: c.targetRefId,
      choices: c.choices.join(', '),
      required: c.required,
      hidden: c.hidden,
      hasData: c.hasData,
    })),
  };
}

/** A whole number typed in a field, or null when the text is not one: the server names the reason. */
function wholeNumber(text: string): number | null {
  const trimmed = text.trim();
  return /^\d{1,9}$/.test(trimmed) ? Number(trimmed) : null;
}

export function structureRequest(draft: SbpStructureDraft, lockVersion?: number): SbpRefRequest {
  return {
    name: draft.name,
    descr: draft.descr,
    codeLen: wholeNumber(draft.codeLen),
    codePad: draft.codePad,
    nameLen: wholeNumber(draft.nameLen),
    ...(lockVersion === undefined ? {} : { lockVersion }),
    columns: draft.columns.map((c) => ({
      id: c.id,
      name: c.name,
      type: c.type,
      textLen: c.type === 'text' ? wholeNumber(c.textLen) : null,
      targetRefId: c.type === 'ref' ? c.targetRefId : null,
      choices: c.type === 'choice' ? c.choices.split(',') : [],
      required: c.required,
      hidden: c.hidden,
    })),
  };
}

/** The reasons a save was refused, one line each, as the server worded them. */
/** A change was refused because the record is no longer at the revision the screen read it at. */
export function isStale(problem: ProblemDetail): boolean {
  return (
    problem.status === 409 && (problem.code === 'revision_conflict' || problem.messageKey === 'error.sbp.stale_version')
  );
}

/** The refusal of a stale change in the words of the server, and that the screen has read the record anew. */
export function staleLines(problem: ProblemDetail, refreshed: string): string[] {
  return [...problemLines(problem), refreshed];
}

/** The same in one line, for a notice above a table. */
export function staleText(problem: ProblemDetail, refreshed: string): string {
  return staleLines(problem, refreshed).join('. ');
}

/** The form of a row after its save was refused: the words of the server and the fields they are about. */
export function rowEditFailed(edit: SbpRowEdit | null, problem: ProblemDetail): SbpRowEdit | null {
  return edit ? { ...edit, errors: problemLines(problem), fields: problemFields(problem) } : edit;
}

/** The words a cell of a row is shown with. */
export function cellWords(i18n: { translate(key: string): string }): {
  yes: string;
  no: string;
  missing: string;
  unnamed: string;
} {
  return {
    yes: i18n.translate('sbp.common.yes'),
    no: i18n.translate('sbp.common.no'),
    missing: i18n.translate('sbp.rows.link_missing'),
    unnamed: i18n.translate('sbp.rows.unnamed'),
  };
}

export function problemLines(problem: ProblemDetail): string[] {
  const lines = (problem.errors ?? []).map((e) => e.message).filter((line) => !!line);
  return lines.length ? lines : [problem.detail || problem.title];
}

/** The fields the server named in a refusal: `code`, `name`, `vals.<column id>`. */
export function problemFields(problem: ProblemDetail): Set<string> {
  return new Set((problem.errors ?? []).map((e) => e.field));
}

/** A date stored as 2026-01-31 shown as 31.01.2026. */
function dayText(value: string): string {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value);
  return match ? `${match[3]}.${match[2]}.${match[1]}` : value;
}

/**
 * The text of a cell of an own column. A link shows "code — name"; a code that is no longer in the other book
 * shows the code and `missing`.
 */
export function cellText(
  column: SbpColumn,
  row: SbpRow,
  words: { yes: string; no: string; missing: string; unnamed: string },
): string {
  const value: SbpCellValue | undefined = row.vals[String(column.id)];
  if (value === undefined || value === null || value === '') return '';
  if (column.type === 'bool') return value ? words.yes : words.no;
  if (column.type === 'date') return dayText(String(value));
  if (column.type === 'ref') {
    const label = row.labels[String(column.id)];
    return label === undefined ? `${value} — ${words.missing}` : `${value} — ${label || words.unnamed}`;
  }
  return String(value);
}
