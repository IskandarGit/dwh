import { ChangeDetectionStrategy, Component, computed, inject, input, output, signal } from '@angular/core';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMTInputComponent } from '@shared/ui-kit/components/forms/input';
import { SbpReportDrag } from './sbp-report-drag';
import { SbpFieldView, SbpShelf } from './sbp-reports.api';

/** A field asked onto a shelf. */
export interface SbpFieldPut {
  field: SbpFieldView;
  shelf: SbpShelf;
}

/**
 * The fields a report may take, on the left of the screen: the cuts (one per reference book, the other roles of a
 * book under it, and the period) and the measures by their names in the headers of the files. A field goes on a
 * shelf by its button or by dragging; pressed again, the button takes it off.
 */
@Component({
  selector: 'app-sbp-report-fields',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [TranslatePipe, SMTButtonComponent, SMTInputComponent],
  templateUrl: './report-fields.component.html',
  styleUrls: ['../sbp.css', './sbp-reports.css'],
})
export class SbpReportFieldsComponent {
  private readonly i18n = inject(I18nService);
  private readonly dragging = inject(SbpReportDrag);

  readonly fields = input.required<SbpFieldView[]>();
  readonly hasLoads = input(true);
  /** Whether two values that are not ratios lie on the shelf: a ratio can be made of them. */
  readonly canRatio = input(false);

  readonly put = output<SbpFieldPut>();
  readonly ratio = output<void>();

  protected readonly search = signal('');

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

  protected readonly dims = computed(() => this.found().filter((field) => field.t !== 'measure'));
  protected readonly measures = computed(() => this.found().filter((field) => field.t === 'measure'));

  protected icon(field: SbpFieldView): string {
    if (field.t === 'period') return 'calendar_month';
    return field.t === 'measure' ? 'tag' : 'sell';
  }

  /** The shelves the field lies on, in words. */
  protected where(field: SbpFieldView): string {
    return field.on.map((shelf) => this.i18n.translate(`sbp.reports.ui.on.${shelf}`)).join(' · ');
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
}

function bookKey(field: SbpFieldView): string {
  const dim = field.dim ?? '';
  const split = dim.indexOf(':');
  return split < 0 ? dim : dim.slice(0, split);
}
