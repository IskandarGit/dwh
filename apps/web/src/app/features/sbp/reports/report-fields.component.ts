import { ChangeDetectionStrategy, Component, computed, inject, input, output, signal } from '@angular/core';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMTDropdownButtonComponent, SMTMenuItem } from '@shared/ui-kit/components/dropdown-button';
import { SMTInputComponent } from '@shared/ui-kit/components/forms/input';
import { SbpReportDrag } from './sbp-report-drag';
import { SbpFieldView, SbpShelf } from './sbp-reports.api';

/** A field asked onto a shelf. */
export interface SbpFieldPut {
  field: SbpFieldView;
  shelf: SbpShelf;
}

/** A cut in the list: the field and the menu of its "put on a shelf" button. */
interface SbpFieldRow {
  field: SbpFieldView;
  menu: SMTMenuItem<SbpShelf>[];
}

/** The shelves a cut may go on, in the order of the menu, each with its sign. */
const MENU: readonly { shelf: SbpShelf; icon: string }[] = [
  { shelf: 'rows', icon: 'table_rows' },
  { shelf: 'cols', icon: 'view_column' },
  { shelf: 'filters', icon: 'filter_alt' },
  { shelf: 'values', icon: 'functions' },
];

/**
 * The fields a report may take, on the left of the screen: the cuts (one per reference book, the other roles of a
 * book under it, and the period) and the measures by their names in the headers of the files. A field goes on a
 * shelf by dragging — its handle says so, and while the report has no value yet, the hint under the title too —
 * or, without a mouse, by its one small button: a cut opens a menu of the shelves, where a shelf the cut lies on
 * is ticked and chosen again takes it off; a measure goes straight to the values and, pressed again, leaves them.
 * A field that lies on a shelf has a tick on its button instead of the plus, and the hint of the button names the
 * shelves. Until the list has come from the server the card says "loading" instead of standing empty; when it did
 * not come, it says so and offers to ask again.
 */
@Component({
  selector: 'app-sbp-report-fields',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [TranslatePipe, SMTButtonComponent, SMTDropdownButtonComponent, SMTInputComponent],
  templateUrl: './report-fields.component.html',
  styleUrls: ['../sbp.css', './sbp-reports.css'],
})
export class SbpReportFieldsComponent {
  private readonly i18n = inject(I18nService);
  private readonly dragging = inject(SbpReportDrag);

  readonly fields = input.required<SbpFieldView[]>();
  readonly hasLoads = input(true);
  /** The list has not come yet: the first answer of the server is awaited. */
  readonly loading = input(false);
  /** The list did not come: the server refused or did not answer. */
  readonly failed = input(false);
  /** Whether two values that are not ratios lie on the shelf: a ratio can be made of them. */
  readonly canRatio = input(false);

  readonly put = output<SbpFieldPut>();
  readonly ratio = output<void>();
  /** The list is asked for again. */
  readonly retry = output<void>();

  protected readonly search = signal('');

  protected readonly dims = computed<SbpFieldRow[]>(() =>
    this.found()
      .filter((field) => field.t !== 'measure')
      .map((field) => ({ field, menu: this.menuOf(field) })),
  );
  protected readonly measures = computed(() => this.found().filter((field) => field.t === 'measure'));
  /** Something lies among the values: the report has a table, and the hint about dragging is not needed. */
  protected readonly hasValues = computed(() => this.fields().some((field) => field.on.includes('values')));

  private readonly found = computed(() => {
    const query = this.search().trim().toLowerCase();
    const fields = this.fields();
    if (!query) return fields;
    // A role of a book is found with its book: the line of the role names the role only.
    const books = new Map(fields.filter((field) => !field.sub && field.dim).map((field) => [bookKey(field), field]));
    return fields.filter((field) => {
      const book = field.sub ? books.get(bookKey(field)) : undefined;
      return field.name.toLowerCase().includes(query) || !!book?.name.toLowerCase().includes(query);
    });
  });

  protected icon(field: SbpFieldView): string {
    if (field.t === 'period') return 'calendar_month';
    return field.t === 'measure' ? 'tag' : 'sell';
  }

  /** The shelves the field lies on, in words after a name: " (rows · filter)"; empty — it lies on none. */
  protected where(field: SbpFieldView): string {
    if (!field.on.length) return '';
    return ` (${field.on.map((shelf) => this.i18n.translate(`sbp.reports.ui.on.${shelf}`)).join(' · ')})`;
  }

  protected key(field: SbpFieldView): string {
    return `${field.t}:${field.dim ?? ''}:${field.sub ? 's' : ''}:${field.name}`;
  }

  protected setSearch(value: unknown): void {
    this.search.set(value === null || value === undefined ? '' : String(value));
  }

  protected drag(event: DragEvent, field: SbpFieldView): void {
    this.dragging.start(event, { field });
  }

  protected dragEnd(): void {
    this.dragging.end();
  }

  /** The shelves a cut may go on; the period is never counted, so it has no "values". */
  private menuOf(field: SbpFieldView): SMTMenuItem<SbpShelf>[] {
    return MENU.filter((item) => item.shelf !== 'values' || field.t === 'level').map((item) => ({
      id: item.shelf,
      label: this.i18n.translate(`sbp.reports.ui.put.${item.shelf}`),
      icon: field.on.includes(item.shelf) ? 'check' : item.icon,
    }));
  }
}

function bookKey(field: SbpFieldView): string {
  const dim = field.dim ?? '';
  const split = dim.indexOf(':');
  return split < 0 ? dim : dim.slice(0, split);
}
