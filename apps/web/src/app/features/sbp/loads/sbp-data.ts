import { SbpCardColumn, SbpKeyCandidate, SbpLoadItem, SbpLoadKey, SbpOriginKind } from '../sbp-loads.api';

/** A text of the dictionary with what goes into it. */
export interface SbpDataText {
  key: string;
  args?: Record<string, string | number>;
}

/** A mark of the check of a load in the list. */
export interface SbpDataBadge extends SbpDataText {
  tone: 'ok' | 'warn' | 'err' | 'plain';
}

/** What the tiles above the list of loads say. */
export interface SbpDataTiles {
  files: number;
  read: number;
  loaded: number;
  rejected: number;
  /** How many loads have rows that are not loaded. */
  withRemarks: number;
  /** The load whose rows were loaded last. */
  last: SbpLoadItem | null;
}

/**
 * The tiles above the list: how many files are loaded, how many of their rows are read, loaded and not loaded, and
 * which load is the last. Only what the server already counted is summed up.
 */
export function dataTiles(loads: readonly SbpLoadItem[]): SbpDataTiles {
  const tiles: SbpDataTiles = { files: loads.length, read: 0, loaded: 0, rejected: 0, withRemarks: 0, last: null };
  for (const item of loads) {
    const counts = item.counts;
    if (counts) {
      tiles.read += counts.read;
      tiles.loaded += counts.loaded;
      tiles.rejected += counts.rejected;
      if (counts.rejected > 0) tiles.withRemarks++;
    }
    if (!tiles.last || whenLoaded(item) > whenLoaded(tiles.last)) tiles.last = item;
  }
  return tiles;
}

/** When the rows of a load were loaded; an older server names only the last change. */
export function whenLoaded(item: SbpLoadItem): string {
  return item.loadedAt ?? item.modifiedAt;
}

/**
 * The marks of the check of a load: the rows that are not loaded, and how the sums stand against the total of the
 * file. A load without counts has none.
 */
export function dataBadges(item: SbpLoadItem): SbpDataBadge[] {
  const counts = item.counts;
  if (!counts) return [];
  const badges: SbpDataBadge[] = [];
  if (counts.rejected > 0) {
    badges.push({ key: 'sbp.data.badge.rejected', args: { n: counts.rejected }, tone: 'warn' });
  }
  if (counts.totalState === 'bad') {
    badges.push({
      key: 'sbp.data.badge.total_bad',
      args: { bad: counts.totalBad, total: counts.totalCols },
      tone: 'err',
    });
  } else {
    badges.push({
      key: `sbp.data.badge.total_${counts.totalState}`,
      tone: counts.totalState === 'ok' ? 'ok' : 'plain',
    });
  }
  return badges;
}

/** Where the period of the rows comes from, in words: the months of the header, a date column, the day of loading. */
export function periodText(source: string | null | undefined, name: string | null | undefined): SbpDataText | null {
  if (!source) return null;
  if (source === 'header' || source === 'load') return { key: `sbp.check.period.${source}` };
  return { key: 'sbp.check.period.column', args: { letters: source, name: name ?? '' } };
}

/** A row of a book as "code · name"; a row without a name of its own — its code alone. */
export function rowLabel(code: string, name: string): string {
  return name && name !== code ? `${code} · ${name}` : code;
}

/** What the whole file belongs to in one book: "book = code · name". */
export function keyText(key: SbpLoadKey): SbpDataText {
  return { key: 'sbp.data.key', args: { book: key.bookName, row: rowLabel(key.code, key.name) } };
}

/** A place a key was found in: the name of the file, of the sheet, a shared floor of the header, a cell above it. */
export function whereText(where: string): SbpDataText {
  const above = 'above:';
  if (where.startsWith(above)) return { key: 'sbp.card.where.above', args: { cell: where.slice(above.length) } };
  return { key: `sbp.card.where.${where}` };
}

/** The rows that fit a load, as one line: "code · name; code · name". */
export function candidateRows(candidates: readonly SbpKeyCandidate[]): string {
  return candidates.map((candidate) => rowLabel(candidate.code, candidate.name)).join('; ');
}

/** The role of a loaded column as a text of the dictionary, or the book and the role of a link as they are named. */
export function columnRole(column: SbpCardColumn): SbpDataText {
  if (column.bookName) {
    return column.roleName
      ? { key: 'sbp.card.role_of_book', args: { book: column.bookName, role: column.roleName } }
      : { key: 'sbp.cols.role.book', args: { name: column.bookName } };
  }
  const plain = ['num', 'date', 'id', 'text'].includes(column.role) ? column.role : 'text';
  return { key: `sbp.cols.role.${plain}` };
}

/** The load a new file is brought for, as the address of the wizard names it; null — for none. */
export function originOfQuery(
  replace: string | null,
  period: string | null,
): { id: number; kind: SbpOriginKind } | null {
  const id = (text: string | null): number | null => {
    const value = Number(text);
    return text !== null && /^[1-9]\d{0,15}$/.test(text) && Number.isSafeInteger(value) ? value : null;
  };
  const replaced = id(replace);
  if (replaced !== null) return { id: replaced, kind: 'replace' };
  const continued = id(period);
  return continued === null ? null : { id: continued, kind: 'period' };
}

/** The address of the wizard that brings a file for a load. */
export function originQuery(kind: SbpOriginKind, id: number): Record<string, number> {
  return kind === 'replace' ? { replace: id } : { period: id };
}
