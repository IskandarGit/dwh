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
  viewChild,
} from '@angular/core';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { SMTAlertComponent } from '@shared/ui-kit/components/alert';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import {
  SbpLayout,
  SbpLook,
  SbpLookRow,
  SbpMeasure,
  buildLook,
  hintOf,
  layoutLook,
  roughMeasure,
  stuckLabels,
} from './sbp-report-look';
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

/** The size the table is drawn in: its texts are measured in the same. */
const FONT_PX = 13;

/** The width of the window of the table until it is measured. */
const ROOM = 900;

/** The gap between the labels in place and the name of an upper cut of the columns that stays in sight. */
const UPPER_GAP = 10;

/** Measures a text the way the browser draws it; null — the browser has nothing to measure with. */
function canvasMeasure(family: string): SbpMeasure | null {
  if (typeof OffscreenCanvas === 'undefined') return null;
  const context = new OffscreenCanvas(1, 1).getContext('2d');
  if (!context) return null;
  return (text, bold) => {
    // A total is drawn in the bold face: its number is measured in the heaviest one, so it is never cut.
    context.font = `${bold ? 700 : 400} ${FONT_PX}px ${family}`;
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
 * The table of a report in the standard look, one for every report: under the name — the periods of its data; the
 * head by the cuts of the columns; the total on top; the rows — grouped under their first cut when subtotals are
 * on; a column of labels for every other cut of the rows. The head, the total and the labels stay in place while
 * the table scrolls. A number is a button: it tells what it is made of. The table can take the whole window; the
 * same button or Escape brings it back.
 */
@Component({
  selector: 'app-sbp-report-table',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [TranslatePipe, SMTAlertComponent, SMTButtonComponent],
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

  readonly asked = output<SbpCellAsked>();

  private readonly wrap = viewChild<ElementRef<HTMLElement>>('wrap');
  private readonly grid = viewChild<ElementRef<HTMLTableElement>>('grid');

  protected readonly full = signal(false);
  /** The width of the window of the table. */
  private readonly room = signal(ROOM);
  /** Counts the fonts that came after the table was drawn: its texts are measured anew after each. */
  private readonly fonts = signal(0);

  protected readonly counted = computed(() => {
    const table = this.table();
    return table && !table.error ? table : null;
  });
  protected readonly lang = computed(() => this.i18n.currentLang());
  protected readonly look = computed<SbpLook | null>(() => {
    const table = this.counted();
    return table ? buildLook(table, this.spec(), this.lang(), this.i18n.translate('sbp.reports.total')) : null;
  });
  protected readonly layout = computed<SbpLayout | null>(() => {
    const look = this.look();
    this.fonts();
    return look ? layoutLook(look, this.measure()) : null;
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

  private observer: ResizeObserver | null = null;

  constructor() {
    afterRenderEffect(() => {
      this.layout();
      this.stuck();
      this.full();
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

  protected hint(text: string): string | null {
    return hintOf(text);
  }

  protected ask(row: SbpLookRow, col: number, value: number, text: string): void {
    const table = this.counted();
    if (!table) return;
    const title = cellTitle(row, table.cols[col].label, this.i18n.translate('sbp.reports.total'));
    this.asked.emit({ rowKey: row.line.key, colKey: table.cols[col].key, value, title, text });
  }

  protected toggleFull(): void {
    this.full.update((on) => !on);
  }

  @HostListener('document:keydown.escape')
  protected leaveFull(): void {
    if (this.full()) this.full.set(false);
  }

  private measure(): SbpMeasure {
    const body = this.document.body;
    const family = body ? this.document.defaultView?.getComputedStyle(body).fontFamily : '';
    return canvasMeasure(family || 'sans-serif') ?? roughMeasure;
  }
}
