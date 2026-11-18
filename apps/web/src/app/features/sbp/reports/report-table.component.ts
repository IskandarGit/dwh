import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  HostListener,
  afterRenderEffect,
  computed,
  inject,
  input,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SBP_FONTS, SbpFormat, SbpTarget } from './sbp-report-format';
import {
  SbpHeadCell,
  SbpLayout,
  SbpLook,
  SbpLookRow,
  SbpMeasure,
  buildLook,
  hintOf,
  layoutLook,
  roughMeasure,
  shapeKey,
  stuckLabels,
  withWidth,
} from './sbp-report-look';
import {
  SbpMarks,
  SbpPainted,
  cellTargets,
  headTargets,
  labelTargets,
  lineTargets,
  marksOf,
  paintLook,
} from './sbp-report-paint';
import { cellTitle } from './sbp-report-view';
import { SbpReportSpec, SbpTableView } from './sbp-reports.api';

/** A cell a person asked "what is it made of" about. */
export interface SbpCellAsked {
  rowKey: string;
  colKey: string;
  value: number;
  title: string;
  text: string;
}

/** A column a person drags to another width: a column of labels by its place, or a value by its place. */
export interface SbpColumnResized {
  kind: 'label' | 'value';
  at: number;
  width: number;
}

/** The size the table is drawn in when the format sets none: its texts are measured in the same. */
const FONT_PX = 13;

/** The width of the window of the table until it is measured. */
const ROOM = 900;

/** The gap between the labels in place and the name of an upper cut of the columns that stays in sight. */
const UPPER_GAP = 10;

/** A column is dragged no narrower and no wider than this. */
const WIDTH_MIN = 40;
const WIDTH_MAX = 600;

/** Measures a text the way the browser draws it; null — the browser has nothing to measure with. */
function canvasMeasure(family: string, size: number): SbpMeasure | null {
  if (typeof OffscreenCanvas === 'undefined') return null;
  const context = new OffscreenCanvas(1, 1).getContext('2d');
  if (!context) return null;
  return (text, bold) => {
    // A total is drawn in the bold face: its number is measured in the heaviest one, so it is never cut.
    context.font = `${bold ? 700 : 400} ${size}px ${family}`;
    return context.measureText(text).width;
  };
}

/**
 * Puts every row of the head under the one above it. The heights of the rows may be fractions of a pixel: the next
 * row starts where the one above ends, rounded down, or the rows of the table show through the gap.
 */
function placeHead(grid: HTMLTableElement): void {
  let top = 0;
  for (const row of Array.from(grid.tHead?.rows ?? [])) {
    for (const cell of Array.from(row.cells)) cell.style.top = `${top}px`;
    top = Math.floor(top + row.getBoundingClientRect().height);
  }
  grid.style.setProperty('--sbp-rpt-head', `${top}px`);
}

/**
 * The table of a report, laid out one way for every report: under the name — the periods of its data; the head by
 * the cuts of the columns; the total on top; the rows — grouped under their first cut when subtotals are on; a
 * column of labels for every other cut of the rows. The head, the total and the labels stay in place while the
 * table scrolls. A number is a button: it tells what it is made of. The table can take the whole window; the same
 * button or Escape brings it back. What the page puts inside this component — the choice of the format, the
 * download — stands in the head of the card, before that button.
 *
 * The table is painted by the format in force. While its format is being set, a click picks a part of the report
 * instead — the title, the head, a row, a column, a number — and the picked part is outlined; the right edge of a
 * head cell is dragged to make its column wider or narrower.
 */
@Component({
  selector: 'app-sbp-report-table',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [TranslatePipe, SMTButtonComponent],
  templateUrl: './report-table.component.html',
  styleUrls: ['../sbp.css', './sbp-reports.css'],
})
export class SbpReportTableComponent {
  private readonly i18n = inject(I18nService);
  private readonly document = inject(DOCUMENT);

  readonly spec = input.required<SbpReportSpec>();
  readonly table = input<SbpTableView | null>(null);
  readonly name = input('');
  readonly hasLoads = input(true);
  readonly busy = input(false);
  /** The format in force; null — the standard one. */
  readonly format = input<SbpFormat | null>(null);
  /** The standard format: what the format in force is told apart from. */
  readonly standard = input<SbpFormat | null>(null);
  /** The format is being set: a click picks a part of the report. */
  readonly formatting = input(false);
  /** The part that is picked. */
  readonly target = input<SbpTarget | null>(null);
  /** The person may drag the columns to other widths. */
  readonly canResize = input(false);

  readonly asked = output<SbpCellAsked>();
  /** The parts a click may mean, the nearest first. */
  readonly picked = output<SbpTarget[]>();
  readonly resized = output<SbpColumnResized>();

  private readonly wrap = viewChild<ElementRef<HTMLElement>>('wrap');
  private readonly grid = viewChild<ElementRef<HTMLTableElement>>('grid');

  protected readonly full = signal(false);
  /** The width of the window of the table. */
  private readonly room = signal(ROOM);
  /** Counts the fonts that came after the table was drawn: its texts are measured anew after each. */
  private readonly fonts = signal(0);
  /** The width the dragged column has now: the table shows it at once, the page learns it when it is let go. */
  private readonly dragged = signal<SbpColumnResized | null>(null);

  protected readonly counted = computed(() => {
    const table = this.table();
    return table && !table.error ? table : null;
  });
  protected readonly lang = computed(() => this.i18n.currentLang());
  protected readonly look = computed<SbpLook | null>(() => {
    const table = this.counted();
    if (!table) return null;
    this.shape();
    const format = untracked(this.format);
    return buildLook(table, this.spec(), this.lang(), this.i18n.translate('sbp.reports.total'), format);
  });
  /** The widths of the columns. */
  protected readonly layout = computed<SbpLayout | null>(() => {
    const look = this.look();
    this.fonts();
    if (!look) return null;
    const dragged = this.dragged();
    const format = dragged ? withWidth(this.format(), look, dragged) : this.format();
    return layoutLook(look, this.measure(), format);
  });
  protected readonly paint = computed<SbpPainted>(() => {
    const look = this.look();
    return paintLook(look ?? EMPTY_LOOK, look ? this.format() : null, this.standard());
  });
  protected readonly marks = computed<SbpMarks>(() => {
    const look = this.look();
    return marksOf(look ?? EMPTY_LOOK, look && this.formatting() ? this.target() : null);
  });
  /** How many columns of labels stay in place. */
  protected readonly stuck = computed(() => {
    const layout = this.layout();
    return layout ? stuckLabels(layout, this.room()) : 1;
  });
  /** Where every column of labels stands from the left edge. */
  protected readonly lefts = computed(() => {
    let left = 0;
    return (this.layout()?.labels ?? []).map((width) => {
      const at = left;
      left += width;
      return at;
    });
  });
  /** Where the name of an upper cut of the columns stays while its columns scroll: right after the labels in place. */
  protected readonly upperLeft = computed(() => {
    const labels = this.layout()?.labels ?? [];
    return labels.slice(0, this.stuck()).reduce((one, other) => one + other, 0) + UPPER_GAP;
  });

  /** Why there is no table yet, in words. */
  protected readonly why = computed(() => {
    if (!this.hasLoads()) return 'sbp.reports.ui.why.no_loads';
    const error = this.table()?.error;
    return error ? `sbp.reports.ui.why.${error}` : 'sbp.reports.ui.why.start';
  });
  /** What of the format the rows depend on: they are built anew only when it changes. */
  private readonly shape = computed(() => shapeKey(this.format()));

  /** The column being dragged: where the pointer took it and how wide it was. */
  private drag: { kind: 'label' | 'value'; at: number; x: number; width: number } | null = null;
  private observer: ResizeObserver | null = null;

  constructor() {
    afterRenderEffect(() => {
      this.layout();
      this.stuck();
      this.full();
      this.paint();
      const grid = this.grid()?.nativeElement;
      if (grid) placeHead(grid);
    });
    afterRenderEffect(() => {
      const wrap = this.wrap()?.nativeElement;
      this.observer?.disconnect();
      this.observer = null;
      if (!wrap || typeof ResizeObserver === 'undefined') return;
      this.observer = new ResizeObserver(() => this.room.set(wrap.clientWidth || ROOM));
      this.observer.observe(wrap);
    });
    // A font that comes late changes the widths of the texts: the columns are counted again.
    const fonts = this.document.fonts as FontFaceSet | undefined;
    const onFont = () => this.fonts.update((count) => count + 1);
    fonts?.addEventListener?.('loadingdone', onFont);
    inject(DestroyRef).onDestroy(() => {
      this.observer?.disconnect();
      fonts?.removeEventListener?.('loadingdone', onFont);
    });
  }

  /** How wide the column of a picked part is now; null — the part has no column of its own. */
  widthOf(target: SbpTarget | null): number | null {
    const layout = this.layout();
    const look = this.look();
    if (!layout || !look || !target) return null;
    if (target.type === 'labelcol') return layout.labels[Number(target.key)] ?? null;
    if (target.type !== 'measure') return null;
    const at = look.keys.indexOf(target.key);
    return at < 0 ? null : (layout.values[at] ?? null);
  }

  protected hint(text: string): string | null {
    return hintOf(text);
  }

  /** A number tells what it is made of — unless the format is being set: then the click picks its part. */
  protected ask(row: SbpLookRow, col: number, value: number, text: string): void {
    const table = this.counted();
    if (!table || this.formatting()) return;
    const title = cellTitle(row, table.cols[col].label, this.i18n.translate('sbp.reports.total'));
    this.asked.emit({ rowKey: row.line.key, colKey: table.cols[col].key, value, title, text });
  }

  /**
   * While the format is being set, a click anywhere in the report — or Enter on what has the focus — picks the
   * part under it: the title, the line under it, a cell of the head, a label of a row, a number. The table hears
   * it once for all its cells; the place of a cell tells what it is.
   */
  @HostListener('click', ['$event'])
  @HostListener('keydown.enter', ['$event'])
  protected pick(event: Event): void {
    const look = this.look();
    const from = event.target as HTMLElement;
    if (!this.formatting() || from.closest('.sbp-rpt-table__grip')) return;
    // Enter on a button is followed by its click: the part is picked once, by the click.
    if (event.type === 'keydown' && from.closest('button')) return;
    const line = from.closest<HTMLElement>('[data-part]')?.dataset['part'];
    if (line === 'title' || line === 'sub') return this.picked.emit(lineTargets(line));
    const cell = from.closest('th,td');
    const row = cell?.parentElement as HTMLTableRowElement | null;
    if (!look || !cell || !row) return;
    const at = Array.prototype.indexOf.call(row.cells, cell) as number;
    if (row.parentElement?.tagName === 'THEAD') {
      const head = look.head[row.sectionRowIndex]?.[at];
      if (head) this.picked.emit(headTargets(look, head, row.sectionRowIndex));
      return;
    }
    const drawn = look.rows[row.sectionRowIndex];
    if (!drawn) return;
    const labels = row.cells.length - look.columns.length;
    this.picked.emit(at >= labels ? cellTargets(look, drawn, at - labels) : labelTargets(look, drawn, at));
  }

  /** The right edge of a head cell is taken: its column follows the pointer until it is let go. */
  protected grip(event: PointerEvent, cell: SbpHeadCell): void {
    const layout = this.layout();
    const look = this.look();
    if (!layout || !look) return;
    event.preventDefault();
    event.stopPropagation();
    const kind = cell.type === 'label' ? 'label' : 'value';
    const at = kind === 'label' ? cell.at : (cell.col - look.heads.length) % look.names.length;
    const width = kind === 'label' ? layout.labels[at] : layout.values[at];
    this.drag = { kind, at, x: event.clientX, width };
    (event.target as HTMLElement).setPointerCapture?.(event.pointerId);
  }

  protected dragTo(event: PointerEvent): void {
    const drag = this.drag;
    if (!drag) return;
    const width = Math.max(WIDTH_MIN, Math.min(WIDTH_MAX, Math.round(drag.width + event.clientX - drag.x)));
    this.dragged.set({ kind: drag.kind, at: drag.at, width });
  }

  protected drop(): void {
    const dragged = this.dragged();
    this.drag = null;
    if (!dragged) return;
    this.resized.emit(dragged);
    this.dragged.set(null);
  }

  protected toggleFull(): void {
    this.full.update((on) => !on);
  }

  @HostListener('document:keydown.escape')
  protected leaveFull(): void {
    if (this.full()) this.full.set(false);
  }

  private measure(): SbpMeasure {
    const format = this.format();
    const body = this.document.body;
    const own = SBP_FONTS[format?.font ?? 'std'];
    const family = own || (body ? this.document.defaultView?.getComputedStyle(body).fontFamily : '');
    const size = format?.size ?? FONT_PX;
    const scale = size / FONT_PX;
    return canvasMeasure(family || 'sans-serif', size) ?? ((text, bold) => roughMeasure(text, bold) * scale);
  }
}

/** Stands for the report while there is none: nothing to paint, nothing to mark. */
const EMPTY_LOOK: SbpLook = {
  rows: [],
  heads: [],
  head: [],
  columns: [],
  names: [],
  kinds: [],
  keys: [],
  decimals: [],
  longest: [],
  leaf: [],
  colCuts: 0,
  colParts: [],
  colTotals: [],
  partLabels: {},
  firstRowHead: '',
};
