import { ChangeDetectionStrategy, Component, computed, inject, input, output, signal } from '@angular/core';
import { TranslatePipe } from '@core/services/i18n.service';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMTCheckboxComponent } from '@shared/ui-kit/components/forms/checkbox';
import {
  SMTSortableActionsDirective,
  SMTSortableItemDirective,
  SMTSortableListComponent,
} from '@shared/ui-kit/components/sortable-list';
import { SbpReportDrag } from './sbp-report-drag';
import { SbpDragged, SbpSelected } from './sbp-report-state';
import { SbpItemView, SbpReportSpec, SbpShelf, SbpShelves } from './sbp-reports.api';

/** A chip of a shelf: its place on the shelf and how it reads. */
export interface SbpChip {
  i: number;
  view: SbpItemView;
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

/**
 * The layout of a report: the shelves "rows", "columns", "values" and "filters" with the fields laid on them.
 * A chip changes its place on a shelf by its handle or by the "up" and "down" buttons; a field of the list on the
 * left and a chip of another shelf are dropped on a shelf by dragging — while one is dragged, the shelves that
 * would take it are lit; every chip opens its setting and is taken off by its own button.
 */
@Component({
  selector: 'app-sbp-report-shelves',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    TranslatePipe,
    SMTButtonComponent,
    SMTCheckboxComponent,
    SMTSortableListComponent,
    SMTSortableItemDirective,
    SMTSortableActionsDirective,
  ],
  templateUrl: './report-shelves.component.html',
  styleUrls: ['../sbp.css', './sbp-reports.css'],
})
export class SbpReportShelvesComponent {
  private readonly dragging = inject(SbpReportDrag);

  readonly spec = input.required<SbpReportSpec>();
  readonly shelves = input.required<SbpShelves>();
  readonly selected = input<SbpSelected | null>(null);

  readonly setup = output<SbpSelected>();
  readonly remove = output<SbpSelected>();
  readonly reorder = output<SbpReorder>();
  readonly dropped = output<SbpDrop>();
  readonly subRows = output<boolean>();
  readonly subCols = output<boolean>();

  protected readonly over = signal<SbpShelf | null>(null);

  protected readonly chips = computed<Record<SbpShelf, SbpChip[]>>(() => {
    const shelves = this.shelves();
    const chips = (views: SbpItemView[]): SbpChip[] => views.map((view, i) => ({ i, view }));
    return {
      rows: chips(shelves.rows),
      cols: chips(shelves.cols),
      values: chips(shelves.values),
      filters: chips(shelves.filters),
    };
  });

  protected readonly list = SHELVES;
  protected readonly byPlace = (chip: SbpChip): number => chip.i;
  protected readonly labelOf = (chip: SbpChip): string => chip.view.label;

  protected isSelected(shelf: SbpShelf, i: number): boolean {
    const selected = this.selected();
    return !!selected && selected.shelf === shelf && selected.i === i;
  }

  protected reordered(shelf: SbpShelf, chips: SbpChip[]): void {
    this.reorder.emit({ shelf, order: chips.map((chip) => chip.i) });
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
}

/** The place a drop falls at: the chip under the pointer, or the one after it when the pointer is in its lower half. */
function dropPlace(event: DragEvent): number | undefined {
  const row = (event.target as HTMLElement | null)?.closest('.smt-sortable-list__row');
  const rows = row?.parentElement?.querySelectorAll(':scope > .smt-sortable-list__row');
  if (!row || !rows) return undefined;
  const at = Array.from(rows).indexOf(row);
  if (at < 0) return undefined;
  const box = row.getBoundingClientRect();
  return at + (event.clientY > box.top + box.height / 2 ? 1 : 0);
}
