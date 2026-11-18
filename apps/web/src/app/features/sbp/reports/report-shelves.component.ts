import { ChangeDetectionStrategy, Component, computed, inject, input, output, signal } from '@angular/core';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMTDropdownButtonComponent, SMTMenuItem } from '@shared/ui-kit/components/dropdown-button';
import { SbpReportDrag } from './sbp-report-drag';
import { SbpDragged, SbpSelected, withAllRows } from './sbp-report-state';
import { SbpItemView, SbpReportSpec, SbpShelf, SbpShelves } from './sbp-reports.api';

/** What the "more" menu of a chip does. */
type SbpChipAct = 'up' | 'down' | 'remove';

/** The totals a report shows or not. */
type SbpTotal = 'rows' | 'cols' | 'all';

/** A chip of a shelf: its place on the shelf, how it reads and the menu of its "more" button. */
export interface SbpChip {
  i: number;
  view: SbpItemView;
  menu: SMTMenuItem<SbpChipAct>[];
}

/** The chips of a shelf in a new order: at every new place — the old place of its chip. */
export interface SbpReorder {
  shelf: SbpShelf;
  order: number[];
}

/** Something dropped on a shelf; `pos` — before which chip, absent — at the end. */
export interface SbpDrop {
  shelf: SbpShelf;
  dragged: SbpDragged;
  pos?: number;
}

const SHELVES: readonly { id: SbpShelf; title: string }[] = [
  { id: 'rows', title: 'sbp.reports.ui.shelf.rows' },
  { id: 'cols', title: 'sbp.reports.ui.shelf.cols' },
  { id: 'values', title: 'sbp.reports.ui.shelf.values' },
  { id: 'filters', title: 'sbp.reports.ui.shelf.filters' },
];

/** The sign of a total in the menu: a ticked box when the report shows it. */
function tick(on: boolean): string {
  return on ? 'check_box' : 'check_box_outline_blank';
}

/**
 * The layout of a report, one strip above the table: the shelves "rows", "columns", "values" and "filters" in a
 * row with the fields laid on them, and the totals at its end. A chip is its name — pressed, it opens the setting
 * of the field — and one quiet "more" button: move up, move down, take off. A field of the list on the left and
 * a chip are dropped on a shelf by dragging, a chip of the same shelf — to another place on it; only while one is
 * dragged, the shelves that would take it are lit.
 */
@Component({
  selector: 'app-sbp-report-shelves',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [TranslatePipe, SMTButtonComponent, SMTDropdownButtonComponent],
  templateUrl: './report-shelves.component.html',
  styleUrls: ['../sbp.css', './sbp-reports.css'],
})
export class SbpReportShelvesComponent {
  private readonly dragging = inject(SbpReportDrag);
  private readonly i18n = inject(I18nService);

  readonly spec = input.required<SbpReportSpec>();
  readonly shelves = input.required<SbpShelves>();
  readonly selected = input<SbpSelected | null>(null);

  readonly setup = output<SbpSelected>();
  readonly remove = output<SbpSelected>();
  readonly reorder = output<SbpReorder>();
  readonly dropped = output<SbpDrop>();
  readonly subRows = output<boolean>();
  readonly subCols = output<boolean>();
  /** The layout after "every row of the reference book" is switched: the rows no file holds are shown or not. */
  readonly respec = output<SbpReportSpec>();

  protected readonly over = signal<SbpShelf | null>(null);

  protected readonly chips = computed<Record<SbpShelf, SbpChip[]>>(() => {
    const shelves = this.shelves();
    const chips = (views: SbpItemView[]): SbpChip[] =>
      views.map((view, i) => ({ i, view, menu: this.menuOf(i, views.length) }));
    return {
      rows: chips(shelves.rows),
      cols: chips(shelves.cols),
      values: chips(shelves.values),
      filters: chips(shelves.filters),
    };
  });

  /** The menu of the totals: each is ticked while the report shows it, and chosen again goes away. */
  protected readonly totals = computed<SMTMenuItem<SbpTotal>[]>(() => [
    { id: 'rows', label: this.i18n.translate('sbp.reports.ui.sub_rows'), icon: tick(this.spec().subRows) },
    { id: 'cols', label: this.i18n.translate('sbp.reports.ui.sub_cols'), icon: tick(this.spec().subCols) },
    { id: 'all', label: this.i18n.translate('sbp.reports.ui.all_rows'), icon: tick(!!this.spec().allRows) },
  ]);

  protected readonly list = SHELVES;

  protected isSelected(shelf: SbpShelf, i: number): boolean {
    const selected = this.selected();
    return !!selected && selected.shelf === shelf && selected.i === i;
  }

  /** What the "more" menu of a chip asks for: a place nearer the start or the end of its shelf, or off the shelf. */
  protected act(shelf: SbpShelf, i: number, act: SbpChipAct): void {
    if (act === 'remove') return this.remove.emit({ shelf, i });
    const to = act === 'up' ? i - 1 : i + 1;
    const order = this.chips()[shelf].map((chip) => chip.i);
    if (to < 0 || to >= order.length) return;
    [order[i], order[to]] = [order[to], order[i]];
    this.reorder.emit({ shelf, order });
  }

  protected total(total: SbpTotal): void {
    if (total === 'rows') this.subRows.emit(!this.spec().subRows);
    else if (total === 'cols') this.subCols.emit(!this.spec().subCols);
    else this.respec.emit(withAllRows(this.spec(), !this.spec().allRows));
  }

  protected dragChip(event: DragEvent, shelf: SbpShelf, i: number): void {
    this.dragging.start(event, { shelf, i });
  }

  protected dragEnd(): void {
    this.dragging.end();
    this.over.set(null);
  }

  /** Whether the shelf would take what is dragged now: such a shelf shows itself as a place to drop. */
  protected fits(shelf: SbpShelf): boolean {
    return this.dragging.fits(shelf);
  }

  /** A shelf takes a drop only of what this screen drags, and only what may lie on it. */
  protected allow(event: DragEvent, shelf: SbpShelf): void {
    if (!this.dragging.fits(shelf)) return;
    event.preventDefault();
    this.over.set(shelf);
  }

  protected leave(event: DragEvent, shelf: SbpShelf): void {
    const zone = event.currentTarget as HTMLElement;
    const to = event.relatedTarget as Node | null;
    if (this.over() === shelf && !(to && zone.contains(to))) this.over.set(null);
  }

  protected drop(event: DragEvent, shelf: SbpShelf): void {
    const dragged = this.dragging.fits(shelf) ? this.dragging.current() : null;
    this.dragging.end();
    this.over.set(null);
    if (!dragged) return;
    event.preventDefault();
    this.dropped.emit({ shelf, dragged, pos: dropPlace(event) });
  }

  private menuOf(i: number, count: number): SMTMenuItem<SbpChipAct>[] {
    return [
      { id: 'up', label: this.i18n.translate('sbp.reports.ui.chip_up'), icon: 'arrow_upward', disabled: i === 0 },
      {
        id: 'down',
        label: this.i18n.translate('sbp.reports.ui.chip_down'),
        icon: 'arrow_downward',
        disabled: i === count - 1,
      },
      { id: 'remove', label: this.i18n.translate('sbp.reports.ui.remove'), icon: 'close', separated: true },
    ];
  }
}

/** The place a drop falls at: the chip under the pointer, or the one after it when the pointer is in its right half. */
function dropPlace(event: DragEvent): number | undefined {
  const chip = (event.target as HTMLElement | null)?.closest('.sbp-rpt-chip');
  const chips = chip?.parentElement?.querySelectorAll(':scope > .sbp-rpt-chip');
  if (!chip || !chips) return undefined;
  const at = Array.from(chips).indexOf(chip);
  if (at < 0) return undefined;
  const box = chip.getBoundingClientRect();
  return at + (event.clientX > box.left + box.width / 2 ? 1 : 0);
}
