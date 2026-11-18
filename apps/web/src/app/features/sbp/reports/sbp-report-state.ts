import {
  SbpAgg,
  SbpFieldView,
  SbpPeriodKind,
  SbpReportSpec,
  SbpScreenView,
  SbpShelf,
  SbpSpecField,
  SbpSpecFilter,
  SbpSpecLevel,
  SbpSpecValue,
} from './sbp-reports.api';

/** The chip whose setting is open: its shelf and its place on it. */
export interface SbpSelected {
  shelf: SbpShelf;
  i: number;
}

/** A report being laid out: the layout and the chip whose setting is open. */
export interface SbpDraft {
  spec: SbpReportSpec;
  selected: SbpSelected | null;
}

/** What is dragged: a field of the list on the left, or a chip of a shelf. */
export type SbpDragged = { field: SbpFieldView } | { shelf: SbpShelf; i: number };

type AnyItem = SbpSpecField | SbpSpecValue | SbpSpecFilter;

const AXES: readonly SbpShelf[] = ['rows', 'cols'];

/** The book of a cut: the part of its key before the role. */
export function bookOf(dim: string | null | undefined): string {
  const key = dim ?? '';
  const split = key.indexOf(':');
  return split < 0 ? key : key.slice(0, split);
}

function sameItem(item: AnyItem, field: { t: string; dim?: string | null; name?: string | null }): boolean {
  if (item.t !== field.t) return false;
  if (item.t === 'level') return (item.dim ?? '') === (field.dim ?? '');
  if (item.t === 'measure') return (item as SbpSpecValue).name === field.name;
  return true;
}

function indexOn(
  spec: SbpReportSpec,
  shelf: SbpShelf,
  field: { t: string; dim?: string | null; name?: string | null },
) {
  return (spec[shelf] as AnyItem[]).findIndex((item) => sameItem(item, field));
}

function without<T>(items: readonly T[], at: number): T[] {
  return items.filter((_item, index) => index !== at);
}

/**
 * The values without the one at `at`: a ratio that was counted from it goes too, and the other ratios keep
 * pointing at the same values.
 */
function valuesWithout(values: readonly SbpSpecValue[], at: number): SbpSpecValue[] {
  const kept = values
    .map((value, old) => ({ value, old }))
    .filter(({ value, old }) => old !== at && !(value.t === 'ratio' && (value.a === at || value.b === at)));
  const place = new Map(kept.map((entry, index) => [entry.old, index]));
  return kept.map(({ value }) =>
    value.t === 'ratio'
      ? { ...value, a: place.get(value.a ?? -1) ?? null, b: place.get(value.b ?? -1) ?? null }
      : value,
  );
}

/** Puts a field on a shelf, or takes it off when it lies there already; null — the field does not go there. */
export function toggleField(spec: SbpReportSpec, field: SbpFieldView, shelf: SbpShelf): SbpReportSpec | null {
  if (shelf === 'values') {
    if (field.t === 'period') return null;
    const at = indexOn(spec, 'values', field);
    if (at >= 0) return { ...spec, values: valuesWithout(spec.values, at) };
    const value: SbpSpecValue =
      field.t === 'measure'
        ? { t: 'measure', name: field.name, agg: field.id ? 'uniq' : 'sum', div: 1 }
        : { t: 'level', dim: field.dim, agg: 'uniq' };
    return { ...spec, values: [...spec.values, value] };
  }
  if (field.t === 'measure') return null;
  if (shelf === 'filters') {
    const at = indexOn(spec, 'filters', field);
    if (at >= 0) return { ...spec, filters: without(spec.filters, at) };
    const filter: SbpSpecFilter =
      field.t === 'period' ? { t: 'period', from: '', to: '' } : { t: 'level', dim: field.dim, codes: [] };
    return { ...spec, filters: [...spec.filters, filter] };
  }
  const at = indexOn(spec, shelf, field);
  if (at >= 0) return { ...spec, [shelf]: without(spec[shelf], at) };
  const other: SbpShelf = shelf === 'rows' ? 'cols' : 'rows';
  const there = indexOn(spec, other, field);
  const item: SbpSpecField = field.t === 'period' ? { t: 'period' } : { t: 'level', dim: field.dim };
  return {
    ...spec,
    [other]: there >= 0 ? without(spec[other], there) : spec[other],
    [shelf]: [...spec[shelf], item],
  };
}

/** Adds the ratio of the second value to the first, in percent; null — fewer than two values to divide. */
export function addRatio(spec: SbpReportSpec): SbpReportSpec | null {
  const plain = spec.values.map((value, index) => (value.t === 'ratio' ? -1 : index)).filter((index) => index >= 0);
  if (plain.length < 2) return null;
  return { ...spec, values: [...spec.values, { t: 'ratio', a: plain[1], b: plain[0], pct: true }] };
}

/** Takes a chip off its shelf. */
export function removeItem(spec: SbpReportSpec, shelf: SbpShelf, at: number): SbpReportSpec | null {
  if (at < 0 || at >= spec[shelf].length) return null;
  if (shelf === 'values') return { ...spec, values: valuesWithout(spec.values, at) };
  return { ...spec, [shelf]: without(spec[shelf] as AnyItem[], at) };
}

/**
 * Lays the chips of a shelf out in a new order: at every new place — the old place of its chip. Ratios point at
 * other values by their places, so the places are told again; the open setting stays with its chip.
 */
export function reorderItems(draft: SbpDraft, shelf: SbpShelf, order: readonly number[]): SbpDraft | null {
  const items = draft.spec[shelf] as AnyItem[];
  const known = new Set(order);
  if (order.length !== items.length || known.size !== items.length || order.some((old) => !items[old])) return null;
  if (order.every((old, index) => old === index)) return null;
  const place = new Map(order.map((old, index) => [old, index]));
  let moved = order.map((old) => items[old]);
  if (shelf === 'values') {
    moved = (moved as SbpSpecValue[]).map((value) =>
      value.t === 'ratio'
        ? { ...value, a: place.get(value.a ?? -1) ?? value.a, b: place.get(value.b ?? -1) ?? value.b }
        : value,
    );
  }
  const selected =
    draft.selected && draft.selected.shelf === shelf
      ? { shelf, i: place.get(draft.selected.i) ?? draft.selected.i }
      : draft.selected;
  return { spec: { ...draft.spec, [shelf]: moved }, selected };
}

/** Moves a chip to another place on its shelf. */
export function moveItem(draft: SbpDraft, shelf: SbpShelf, from: number, to: number): SbpDraft | null {
  const size = draft.spec[shelf].length;
  if (from < 0 || from >= size) return null;
  const target = Math.max(0, Math.min(to, size - 1));
  if (target === from) return null;
  const order = Array.from({ length: size }, (_item, index) => index);
  order.splice(from, 1);
  order.splice(target, 0, from);
  return reorderItems(draft, shelf, order);
}

/**
 * Drops what is dragged on a shelf at a place (absent — at the end): a field of the list goes on the shelf, a chip
 * of the same shelf changes its place, a chip of another shelf moves over (values only among themselves).
 */
export function dropOnShelf(draft: SbpDraft, shelf: SbpShelf, dragged: SbpDragged, pos?: number): SbpDraft | null {
  if ('field' in dragged) {
    const spec = toggleField(draft.spec, dragged.field, shelf);
    return spec ? { spec, selected: draft.selected } : null;
  }
  const source = draft.spec[dragged.shelf] as AnyItem[];
  const item = source[dragged.i];
  if (!item) return null;
  const size = draft.spec[shelf].length;
  const at = pos === undefined ? size : Math.max(0, Math.min(pos, size));
  if (dragged.shelf === shelf) return moveItem(draft, shelf, dragged.i, at > dragged.i ? at - 1 : at);
  if (dragged.shelf === 'values' || shelf === 'values' || item.t === 'measure') return null;
  if (indexOn(draft.spec, shelf, item) >= 0) return null;
  let spec: SbpReportSpec = { ...draft.spec, [dragged.shelf]: without(source, dragged.i) };
  if (AXES.includes(shelf)) {
    const other: SbpShelf = shelf === 'rows' ? 'cols' : 'rows';
    const there = indexOn(spec, other, item);
    if (there >= 0) spec = { ...spec, [other]: without(spec[other], there) };
  }
  const dim = (item as SbpSpecField).dim;
  const placed: AnyItem =
    shelf === 'filters'
      ? item.t === 'period'
        ? { t: 'period', from: '', to: '' }
        : { t: 'level', dim, codes: [] }
      : item.t === 'period'
        ? { t: 'period' }
        : { t: 'level', dim };
  const target = [...(spec[shelf] as AnyItem[])];
  target.splice(Math.min(at, target.length), 0, placed);
  return { spec: { ...spec, [shelf]: target }, selected: null };
}

function withItem<T extends AnyItem>(spec: SbpReportSpec, shelf: SbpShelf, at: number, change: (item: T) => T) {
  const items = spec[shelf] as unknown as T[];
  if (at < 0 || at >= items.length) return spec;
  return { ...spec, [shelf]: items.map((item, index) => (index === at ? change(item) : item)) };
}

function withLevel(spec: SbpReportSpec, dim: string, change: (level: SbpSpecLevel) => SbpSpecLevel): SbpReportSpec {
  return { ...spec, levels: { ...spec.levels, [dim]: change(spec.levels[dim] ?? {}) } };
}

/** Takes the cut of a chip in another role; how the cut is signed and ordered goes over to the new role. */
export function setRole(spec: SbpReportSpec, shelf: SbpShelf, at: number, dim: string): SbpReportSpec {
  const old = (spec[shelf][at] as SbpSpecField | undefined)?.dim ?? '';
  if (!old || old === dim) return spec;
  let next = withItem<AnyItem>(spec, shelf, at, (item) => ({ ...item, dim }));
  if (!next.levels[dim] && next.levels[old]) {
    next = { ...next, levels: { ...next.levels, [dim]: structuredClone(next.levels[old]) } };
  }
  return next;
}

/** What the rows of a cut are signed with; none chosen — with the name. */
export function setLabels(spec: SbpReportSpec, dim: string, labels: string[]): SbpReportSpec {
  return withLevel(spec, dim, (level) => ({ ...level, labels: labels.length ? labels : ['name'] }));
}

export function setSort(spec: SbpReportSpec, dim: string, sort: string): SbpReportSpec {
  return withLevel(spec, dim, (level) => ({ ...level, sort }));
}

export function setMerged(spec: SbpReportSpec, dim: string, byLabel: boolean): SbpReportSpec {
  return withLevel(spec, dim, (level) => ({ ...level, byLabel }));
}

/** The way a load reaches a cut, when it has several. */
export function setPath(spec: SbpReportSpec, dim: string, loadId: number, key: string): SbpReportSpec {
  return withLevel(spec, dim, (level) => ({ ...level, paths: { ...(level.paths ?? {}), [String(loadId)]: key } }));
}

export function setCodes(spec: SbpReportSpec, at: number, codes: string[]): SbpReportSpec {
  return withItem<SbpSpecFilter>(spec, 'filters', at, (filter) => ({ ...filter, codes }));
}

export function setRange(spec: SbpReportSpec, at: number, from: string, to: string): SbpReportSpec {
  return withItem<SbpSpecFilter>(spec, 'filters', at, (filter) => ({ ...filter, from: from.trim(), to: to.trim() }));
}

/** The revision a load had when the report shown was counted: a change of the load from the report names it. */
export function shownRevision(view: SbpScreenView | null, loadId: number): number | null {
  return view?.sources.list.find((one) => one.loadId === loadId)?.revision ?? null;
}

export function setPeriodKind(spec: SbpReportSpec, periodKind: SbpPeriodKind): SbpReportSpec {
  return { ...spec, periodKind };
}

export function setAgg(spec: SbpReportSpec, at: number, agg: SbpAgg): SbpReportSpec {
  return withItem<SbpSpecValue>(spec, 'values', at, (value) => ({ ...value, agg }));
}

export function setDiv(spec: SbpReportSpec, at: number, div: number): SbpReportSpec {
  return withItem<SbpSpecValue>(spec, 'values', at, (value) => ({ ...value, div: div || 1 }));
}

export function setRatio(spec: SbpReportSpec, at: number, change: Partial<Pick<SbpSpecValue, 'a' | 'b' | 'pct'>>) {
  return withItem<SbpSpecValue>(spec, 'values', at, (value) => ({ ...value, ...change }));
}

/** Whether a report can be counted: a value and at least one field on rows or columns. */
export function canBuild(spec: SbpReportSpec): boolean {
  return spec.values.length > 0 && (spec.rows.length > 0 || spec.cols.length > 0);
}

/** How many values a ratio may be made of: the ones that are not ratios themselves. */
export function plainValues(spec: SbpReportSpec): number {
  return spec.values.filter((value) => value.t !== 'ratio').length;
}

/**
 * Every row of the reference book of the rows, or only the rows the files hold. A report with no value yet gets the
 * count of the rows of data, so the list of the book is drawn at once: a row no file holds has an empty cell.
 */
export function withAllRows(spec: SbpReportSpec, allRows: boolean): SbpReportSpec {
  const last = [...spec.rows].reverse().find((field) => field.t === 'level' && field.dim);
  const values: SbpSpecValue[] =
    allRows && spec.values.length === 0 && last ? [{ t: 'level', dim: last.dim, agg: 'count' }] : spec.values;
  return { ...spec, allRows, values };
}
