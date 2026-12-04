import { SbpText } from './sbp-report-view';

/**
 * How a report looks: the settings of the whole table and what its parts are painted with. A part is named by
 * what it is in any report — the title, the head, the total, the subtotals, a kind of values, a value, a group of
 * columns, a row — never by a cell, so one format fits every report.
 *
 * Two layers: the format of the organization, whole, one for all its reports; and what one report changes over it.
 */

/** What a part is painted with; what is absent is not said here and comes from the parts under it. */
export interface SbpPaint {
  /** The colour of the cell, "#RRGGBB"; empty — no fill, whatever the parts under say. */
  fill?: string | null;
  color?: string | null;
  bold?: boolean | null;
  italic?: boolean | null;
  /** How many decimals a value or a kind of values has. */
  dec?: number | null;
  /** How wide a column of a value or of labels is, in pixels. */
  width?: number | null;
}

export type SbpSection = 'parts' | 'kinds' | 'measures' | 'groups' | 'rows' | 'labelW';

export type SbpPaints = Record<string, SbpPaint>;

export interface SbpFormat {
  font?: string | null;
  size?: number | null;
  titleSize?: number | null;
  rowH?: number | null;
  grid?: string | null;
  gridColor?: string | null;
  sepColor?: string | null;
  align?: string | null;
  headAlign?: string | null;
  /** The decimals of the numbers: "auto", "0", "1", "2" or "asis". */
  dec?: string | null;
  upper?: boolean | null;
  wrap?: boolean | null;
  showSub?: boolean | null;
  stickyTotal?: boolean | null;
  zeroColor?: string | null;
  negColor?: string | null;
  repeat?: boolean | null;
  wrapLabels?: boolean | null;
  parts?: SbpPaints | null;
  kinds?: SbpPaints | null;
  measures?: SbpPaints | null;
  groups?: SbpPaints | null;
  rows?: SbpPaints | null;
  labelW?: SbpPaints | null;
}

export const SBP_SCALARS = [
  'font',
  'size',
  'titleSize',
  'rowH',
  'grid',
  'gridColor',
  'sepColor',
  'align',
  'headAlign',
  'dec',
  'upper',
  'wrap',
  'showSub',
  'stickyTotal',
  'zeroColor',
  'negColor',
  'repeat',
  'wrapLabels',
] as const;

export type SbpScalar = (typeof SBP_SCALARS)[number];

export const SBP_SECTIONS: SbpSection[] = ['parts', 'kinds', 'measures', 'groups', 'rows', 'labelW'];

/** What of a paint goes to a cell as it is; the decimals and the width go their own ways. */
const PROPS = ['fill', 'color', 'bold', 'italic'] as const;

export type SbpPaintProp = (typeof PROPS)[number] | 'dec' | 'width';

/** The fonts a format offers: how the browser names them; the first is the font of the program itself. */
export const SBP_FONTS: Record<string, string> = {
  std: '',
  calibri: "Calibri, Carlito, 'Segoe UI', sans-serif",
  arial: 'Arial, Helvetica, sans-serif',
  times: "'Times New Roman', Times, serif",
};

/** The fills and the colours of text the panel offers; any other colour is picked by hand. */
export const SBP_FILLS = [
  '#F3F6FA',
  '#DCE6F5',
  '#DAE3F3',
  '#DEEBF7',
  '#E2F0D9',
  '#D9F2EE',
  '#FFF2CC',
  '#FFFF00',
  '#FBE5D6',
  '#F8CBAD',
  '#FDE2E2',
  '#E7E6E6',
  '#DBDBDB',
];

export const SBP_INKS = ['#111827', '#667085', '#C00000', '#1F4E79', '#1E6B3A', '#8A5A00', '#6D28D9'];

/** A fill that says "no fill here", whatever the parts under say. */
export const NO_FILL = '';

/** Where a change goes: to the format of the organization or to the report alone. */
export type SbpScope = 'org' | 'rep';

/** A part of the report a person picked, to change how it looks. */
export interface SbpTarget {
  type: 'part' | 'kind' | 'measure' | 'group' | 'row' | 'labelcol';
  key: string;
  label: SbpText;
}

/**
 * The formats of a screen: the one chosen from the list (`base`), the same with what the person changed and has
 * not saved yet (`org`), and what the report on the screen changes over it (`rep`).
 */
export interface SbpFormatState {
  id: string;
  base: SbpFormat;
  org: SbpFormat;
  rep: SbpFormat;
}

function clone<T>(value: T): T {
  return JSON.parse(JSON.stringify(value)) as T;
}

/** The section of a format a picked part lives in. */
export function sectionOf(target: Pick<SbpTarget, 'type'>): SbpSection {
  const sections: Record<SbpTarget['type'], SbpSection> = {
    part: 'parts',
    kind: 'kinds',
    measure: 'measures',
    group: 'groups',
    row: 'rows',
    labelcol: 'labelW',
  };
  return sections[target.type];
}

/** What a format says of a part; nothing — an empty paint. */
export function paintOf(format: SbpFormat, section: SbpSection, key: string): SbpPaint {
  return format[section]?.[key] ?? {};
}

/**
 * The format in force: the one of the organization with what the report changes laid over it, setting by setting
 * and inside a part — colour by colour.
 */
export function overFormat(org: SbpFormat, rep: SbpFormat | null | undefined): SbpFormat {
  const format = clone(org);
  if (!rep) return format;
  const scalars = format as Record<string, unknown>;
  for (const key of SBP_SCALARS) {
    const value = rep[key];
    if (value !== null && value !== undefined) scalars[key] = value;
  }
  for (const section of SBP_SECTIONS) {
    const under: SbpPaints = format[section] ?? {};
    for (const [key, paint] of Object.entries(rep[section] ?? {})) {
      under[key] = { ...under[key], ...dropEmpty(paint) };
    }
    format[section] = under;
  }
  return format;
}

function dropEmpty(paint: SbpPaint): SbpPaint {
  const kept: Record<string, unknown> = {};
  for (const [key, value] of Object.entries(paint)) {
    if (value !== null && value !== undefined) kept[key] = value;
  }
  return kept as SbpPaint;
}

/** Lays the fill, the colour, the bold and the italic of a paint over another. */
export function pick(onto: SbpPaint, paint: SbpPaint | null | undefined): void {
  if (!paint) return;
  for (const prop of PROPS) {
    const value = paint[prop];
    if (value !== null && value !== undefined) (onto as Record<string, unknown>)[prop] = value;
  }
}

/** The layers a person may change: the format of the organization, what the report changes over it. */
export interface SbpLayers {
  org: boolean;
  rep: boolean;
}

const BOTH: SbpLayers = { org: true, rep: true };

function layer(state: SbpFormatState, scope: SbpScope): SbpFormat {
  return scope === 'org' ? state.org : state.rep;
}

/** Sets one thing of a picked part, in the format of the organization or in the report alone. */
export function setProp(
  state: SbpFormatState,
  scope: SbpScope,
  target: Pick<SbpTarget, 'type' | 'key'>,
  prop: SbpPaintProp,
  value: string | number | boolean,
  layers: SbpLayers = BOTH,
): SbpFormatState {
  const next = clone(state);
  const section = sectionOf(target);
  const format = layer(next, scope);
  const paints: SbpPaints = format[section] ?? {};
  paints[target.key] = { ...paints[target.key], [prop]: value };
  format[section] = paints;
  // What is set for the organization takes the place of what the report said of the same.
  if (scope === 'org' && layers.rep) delete next.rep[section]?.[target.key]?.[prop];
  return prune(next);
}

/** Sets a setting of the whole table. */
export function setScalar(
  state: SbpFormatState,
  scope: SbpScope,
  key: SbpScalar,
  value: string | number | boolean,
  layers: SbpLayers = BOTH,
): SbpFormatState {
  const next = clone(state);
  (layer(next, scope) as Record<string, unknown>)[key] = value;
  if (scope === 'org' && layers.rep) delete next.rep[key];
  return next;
}

/** Takes one thing of a picked part away from the layers: it is then as the parts under say. */
export function dropProp(
  state: SbpFormatState,
  target: Pick<SbpTarget, 'type' | 'key'>,
  prop: SbpPaintProp,
  layers: SbpLayers = BOTH,
): SbpFormatState {
  const next = clone(state);
  const section = sectionOf(target);
  if (layers.org) delete next.org[section]?.[target.key]?.[prop];
  if (layers.rep) delete next.rep[section]?.[target.key]?.[prop];
  return prune(next);
}

/** Brings a picked part back to what the format chosen from the list says of it. */
export function resetTarget(
  state: SbpFormatState,
  target: Pick<SbpTarget, 'type' | 'key'>,
  layers: SbpLayers = BOTH,
): SbpFormatState {
  const next = clone(state);
  const section = sectionOf(target);
  if (layers.rep) delete next.rep[section]?.[target.key];
  if (!layers.org) return prune(next);
  const paints: SbpPaints = next.org[section] ?? {};
  const was = state.base[section]?.[target.key];
  if (was) paints[target.key] = clone(was);
  else delete paints[target.key];
  if (target.type === 'part' && !paints[target.key]) paints[target.key] = {};
  next.org[section] = paints;
  return prune(next);
}

/** A paint that says nothing is left out of the report's own changes, and a section with no paints too. */
function prune(state: SbpFormatState): SbpFormatState {
  for (const section of SBP_SECTIONS) {
    const paints = state.rep[section];
    if (!paints) continue;
    for (const key of Object.keys(paints)) {
      if (!Object.keys(dropEmpty(paints[key])).length) delete paints[key];
    }
    if (!Object.keys(paints).length) delete state.rep[section];
  }
  return state;
}

/** How many things the report changes over the format of the organization. */
export function countOwn(rep: SbpFormat | null | undefined): number {
  if (!rep) return 0;
  let count = 0;
  for (const key of SBP_SCALARS) {
    if (rep[key] !== null && rep[key] !== undefined) count++;
  }
  for (const section of SBP_SECTIONS) {
    for (const paint of Object.values(rep[section] ?? {})) count += Object.keys(dropEmpty(paint)).length;
  }
  return count;
}

/** A format with nothing that says nothing: for telling two formats apart. */
function canon(format: SbpFormat): string {
  const scalars = format as Record<string, unknown>;
  const out: Record<string, unknown> = {};
  for (const key of SBP_SCALARS) {
    if (scalars[key] !== null && scalars[key] !== undefined) out[key] = scalars[key];
  }
  for (const section of SBP_SECTIONS) {
    const paints: Record<string, SbpPaint> = {};
    for (const key of Object.keys(format[section] ?? {}).sort()) {
      const paint = dropEmpty(format[section]?.[key] ?? {});
      const sorted: Record<string, unknown> = {};
      for (const prop of Object.keys(paint).sort()) sorted[prop] = (paint as Record<string, unknown>)[prop];
      if (Object.keys(sorted).length) paints[key] = sorted as SbpPaint;
    }
    out[section] = paints;
  }
  return JSON.stringify(out);
}

/** Two formats say the same. */
export function sameFormat(one: SbpFormat, other: SbpFormat): boolean {
  return canon(one) === canon(other);
}

/** The report's own changes with nothing in them; null — the report changes nothing. */
export function ownOrNull(rep: SbpFormat | null | undefined): SbpFormat | null {
  return rep && countOwn(rep) > 0 ? rep : null;
}

/** The colours of a format, each named by where it stands. */
function colorsOf(format: SbpFormat): Map<string, string> {
  const colors = new Map<string, string>();
  for (const key of ['gridColor', 'sepColor', 'zeroColor', 'negColor'] as const) {
    if (format[key]) colors.set(key, String(format[key]).toUpperCase());
  }
  for (const section of SBP_SECTIONS) {
    for (const [key, paint] of Object.entries(format[section] ?? {})) {
      if (paint.fill !== null && paint.fill !== undefined) {
        colors.set(`${section}.${key}.fill`, paint.fill.toUpperCase());
      }
      if (paint.color) colors.set(`${section}.${key}.color`, paint.color.toUpperCase());
    }
  }
  return colors;
}

/**
 * The format has a colour of its own: one the standard format does not have in the same place. Such a report is
 * drawn as a sheet — on white, in the exact colours of the format, whatever the theme of the screen.
 */
export function hasOwnColors(format: SbpFormat, standard: SbpFormat): boolean {
  const own = colorsOf(format);
  const usual = colorsOf(standard);
  if (own.size !== usual.size) return true;
  for (const [place, color] of own) {
    if (usual.get(place) !== color) return true;
  }
  return false;
}
