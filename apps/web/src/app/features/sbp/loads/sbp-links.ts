import { SbpLinkBook, SbpLinkColumn, SbpLinkColumnEdit, SbpLinkLine, SbpLinksView } from '../sbp-loads.api';

/** How many steps a link further on has at most. */
export const SBP_LINK_STEPS_MAX = 8;

const STEP = '>';

/**
 * A column of a file on the page of links while a person works on it: the name of its field and the marked steps
 * further on, each by its way — the keys of the link columns walked — with the name written at it. A marked step
 * with no name only leads on; with a name it is a field of reports.
 */
export interface SbpLinkDraft {
  letters: string;
  name: string;
  bookId: number;
  field: string;
  marks: Record<string, string>;
}

/** The key of a way: the keys of its link columns in a row. */
export function wayKey(hops: readonly string[]): string {
  return hops.join(STEP);
}

function hopsOf(key: string): string[] {
  return key.split(STEP);
}

/** The columns as the server holds them, ready to be worked on: every step of a kept link is marked. */
export function draftsOf(view: SbpLinksView): SbpLinkDraft[] {
  return view.columns.map((column) => ({
    letters: column.letters,
    name: column.name,
    bookId: column.bookId,
    field: column.field,
    marks: marksOf(column),
  }));
}

function marksOf(column: SbpLinkColumn): Record<string, string> {
  const marks: Record<string, string> = {};
  for (const link of column.links) {
    for (let steps = 1; steps < link.hops.length; steps++) {
      const key = wayKey(link.hops.slice(0, steps));
      marks[key] = marks[key] ?? '';
    }
    marks[wayKey(link.hops)] = link.name;
  }
  return marks;
}

export function marked(draft: SbpLinkDraft, hops: readonly string[]): boolean {
  return wayKey(hops) in draft.marks;
}

export function nameAt(draft: SbpLinkDraft, hops: readonly string[]): string {
  return draft.marks[wayKey(hops)] ?? '';
}

/** A marked step that has a marked step after it: it leads on, and needs no name. */
export function leadsOn(draft: SbpLinkDraft, hops: readonly string[]): boolean {
  const prefix = wayKey(hops) + STEP;
  return Object.keys(draft.marks).some((key) => key.startsWith(prefix));
}

/** The last marked step of a way has no name: the way would be no field, and it cannot be kept so. */
export function nameMissing(draft: SbpLinkDraft, hops: readonly string[]): boolean {
  return marked(draft, hops) && !nameAt(draft, hops).trim() && !leadsOn(draft, hops);
}

/** The column with a step marked, or with the mark taken away together with every step after it. */
export function withMark(draft: SbpLinkDraft, hops: readonly string[], on: boolean): SbpLinkDraft {
  const key = wayKey(hops);
  const marks: Record<string, string> = {};
  for (const [other, name] of Object.entries(draft.marks)) {
    if (on || (other !== key && !other.startsWith(key + STEP))) marks[other] = name;
  }
  if (on) marks[key] = marks[key] ?? '';
  return { ...draft, marks };
}

export function withName(draft: SbpLinkDraft, hops: readonly string[], name: string): SbpLinkDraft {
  return marked(draft, hops) ? { ...draft, marks: { ...draft.marks, [wayKey(hops)]: name } } : draft;
}

/** Whether every column may be kept: no way ends with a step that has no name. */
export function draftsReady(drafts: readonly SbpLinkDraft[]): boolean {
  return drafts.every((draft) => Object.keys(draft.marks).every((key) => !nameMissing(draft, hopsOf(key))));
}

/** What is sent to be kept: the name of the field of every column and its named ways. */
export function editsOf(drafts: readonly SbpLinkDraft[]): SbpLinkColumnEdit[] {
  return drafts.map((draft) => ({
    letters: draft.letters,
    field: draft.field.trim(),
    // The ways go in the order of their keys: an object lists number-like keys first, which is no order of a person.
    links: Object.entries(draft.marks)
      .filter(([, name]) => name.trim())
      .sort(([one], [other]) => one.localeCompare(other))
      .map(([key, name]): SbpLinkLine => ({ hops: hopsOf(key), name: name.trim() })),
  }));
}

/**
 * Whether a person changed anything since the columns were read: a name, or a mark — a mark that has no name yet
 * too, so "save" is there to say that the name is missing.
 */
export function draftsChanged(view: SbpLinksView, drafts: readonly SbpLinkDraft[]): boolean {
  return JSON.stringify(draftsOf(view).map(plain)) !== JSON.stringify(drafts.map(plain));
}

function plain(draft: SbpLinkDraft): [string, string, [string, string][]] {
  const marks = Object.entries(draft.marks)
    .map(([key, name]): [string, string] => [key, name.trim()])
    .sort(([one], [other]) => one.localeCompare(other));
  return [draft.letters, draft.field.trim(), marks];
}

/**
 * The links a person may mark after a way: the link columns of the book the way ends at, without a link into its
 * own book that the way has walked already. Such a step is taken once in a way — taken again it only puts the same
 * book under itself, on and on.
 */
export function linksAfter(
  books: readonly SbpLinkBook[],
  fromBookId: number,
  hops: readonly string[],
): SbpLinkBook['links'] {
  const book = bookAt(books, fromBookId, hops);
  if (!book || hops.length >= SBP_LINK_STEPS_MAX) return [];
  return book.links.filter((link) => link.target !== book.id || !hops.includes(link.key));
}

/** The book a way from a book ends at; null — a step is no link column of its book. */
export function bookAt(books: readonly SbpLinkBook[], fromBookId: number, hops: readonly string[]): SbpLinkBook | null {
  let book = books.find((one) => one.id === fromBookId) ?? null;
  for (const key of hops) {
    const link = book?.links.find((one) => one.key === key);
    book = link ? (books.find((one) => one.id === link.target) ?? null) : null;
    if (!book) return null;
  }
  return book;
}
