import { ProblemDetail } from '@core/models/common.models';
import { SbpCellValue, SbpColType, SbpColumn, SbpRef, SbpRefRequest, SbpRolesRequest, SbpRow } from '../sbp-refs.api';

/** A column while a person edits it: lengths and list values are still the text typed. */
export interface SbpColumnDraft {
  id: number | null;
  /** How a composite column lists this column as a part: the id of a saved column, a word of its own for a new one. */
  key: string;
  name: string;
  type: SbpColType;
  textLen: string;
  targetRefId: number | null;
  choices: string;
  required: boolean;
  hidden: boolean;
  /** Some row holds a value: the kind of the column is locked. */
  hasData: boolean;
  /** What a composite column is built of, in order: `code`, `name` or the `key` of another column. */
  parts: string[];
}

/** A part a composite column is, or may be, built of. */
export interface SbpPartChoice {
  key: string;
  label: string;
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

/** A role while a person edits it: `id` null — a new one; the main role keeps the id the server gave it. */
export interface SbpRoleDraft {
  id: number | null;
  name: string;
  main: boolean;
}

/** The roles of a book while a person edits them: the switch and the roles, the main one first. */
export interface SbpRolesDraft {
  on: boolean;
  roles: SbpRoleDraft[];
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

/**
 * What is sent to save the row: an unticked box is "no"; an empty cell of another kind is not sent, and neither is
 * a composite column — the program builds it.
 */
export function rowRequest(
  edit: SbpRowEdit,
  columns: SbpColumn[],
): { code: string; name: string; vals: Record<string, SbpCellValue> } {
  const vals: Record<string, SbpCellValue> = {};
  for (const column of columns) {
    if (column.type === 'composite') continue;
    const value = edit.vals[String(column.id)];
    vals[String(column.id)] = column.type === 'bool' ? value === true : (value ?? null);
  }
  return { code: edit.code, name: edit.name, vals };
}

export function emptyStructureDraft(): SbpStructureDraft {
  return { name: '', descr: '', codeLen: '10', codePad: false, nameLen: '200', columns: [] };
}

/** @param others the columns of the draft: the new one gets a `key` none of them has */
export function newColumnDraft(others: SbpColumnDraft[] = []): SbpColumnDraft {
  const taken = others.map((column) => /^new-(\d+)$/.exec(column.key)).map((match) => (match ? Number(match[1]) : 0));
  return {
    id: null,
    key: `new-${Math.max(0, ...taken) + 1}`,
    name: '',
    type: 'text',
    textLen: '100',
    targetRefId: null,
    choices: '',
    required: false,
    hidden: false,
    hasData: false,
    parts: [],
  };
}

/** Whether a composite column may be built of this one: it is shown and holds a text — no tick, no other composite. */
function mayBePart(column: SbpColumnDraft): boolean {
  return !column.hidden && column.type !== 'composite' && column.type !== 'bool';
}

/**
 * What a composite column of the draft may be built of: the code and the name of the row, then the other columns
 * that hold a text and have a name.
 */
export function partChoices(draft: SbpStructureDraft, words: { code: string; name: string }): SbpPartChoice[] {
  return [
    { key: 'code', label: words.code },
    { key: 'name', label: words.name },
    ...draft.columns
      .filter((column) => mayBePart(column) && !!column.name.trim())
      .map((column) => ({ key: column.key, label: column.name.trim() })),
  ];
}

/** The draft with the parts that may no longer be parts — a hidden column, a tick — taken out of its composite columns. */
export function withoutLostParts(draft: SbpStructureDraft): SbpStructureDraft {
  const kept = new Set(['code', 'name', ...draft.columns.filter(mayBePart).map((column) => column.key)]);
  return {
    ...draft,
    columns: draft.columns.map((column) =>
      column.parts.every((part) => kept.has(part))
        ? column
        : { ...column, parts: column.parts.filter((part) => kept.has(part)) },
    ),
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
      key: String(c.id),
      name: c.name,
      type: c.type,
      textLen: c.textLen === null ? '' : String(c.textLen),
      targetRefId: c.targetRefId,
      choices: c.choices.join(', '),
      required: c.required,
      hidden: c.hidden,
      hasData: c.hasData,
      parts: [...c.parts],
    })),
  };
}

export function rolesDraftOf(ref: SbpRef): SbpRolesDraft {
  return { on: ref.rolesOn, roles: ref.roles.map((role) => ({ id: role.id, name: role.name, main: role.main })) };
}

/** The roles as the server takes them: the main role by its name, the others by id (a new one has none). */
export function rolesRequest(draft: SbpRolesDraft): SbpRolesRequest {
  return {
    enabled: draft.on,
    mainName: draft.roles.find((role) => role.main)?.name ?? '',
    added: draft.roles.filter((role) => !role.main).map((role) => ({ id: role.id, name: role.name })),
  };
}

/** A whole number typed in a field, or null when the text is not one: the server names the reason. */
function wholeNumber(text: string): number | null {
  const trimmed = text.trim();
  return /^\d{1,9}$/.test(trimmed) ? Number(trimmed) : null;
}

export function structureRequest(draft: SbpStructureDraft, lockVersion?: number, roles?: SbpRolesDraft): SbpRefRequest {
  return {
    ...(roles === undefined ? {} : { roles: rolesRequest(roles) }),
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
      ...(c.id === null ? { key: c.key } : {}),
      ...(c.type === 'composite' ? { parts: c.parts } : {}),
    })),
  };
}

/** A change was refused because the record is no longer at the revision the screen read it at. */
export function isStale(problem: ProblemDetail): boolean {
  return (
    problem.status === 409 && (problem.code === 'revision_conflict' || problem.messageKey === 'error.sbp.stale_version')
  );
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

/**
 * The name a row goes by: its own, and without one — the value of the first composite column of its book that
 * holds something.
 */
export function rowName(row: SbpRow, columns: SbpColumn[]): string {
  if (row.name.trim()) return row.name;
  for (const column of columns) {
    const value = column.hidden || column.type !== 'composite' ? null : row.vals[String(column.id)];
    if (typeof value === 'string' && value.trim()) return value;
  }
  return '';
}

/** The reasons a save was refused, one line each, as the server worded them. */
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
