import {
  ChangeDetectionStrategy,
  Component,
  HostListener,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { SMTAlertComponent } from '@shared/ui-kit/components/alert';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SbpTableRow, arrangeRows, cellTitle, columnTints, formatCell } from './sbp-report-view';
import { SbpReportSpec, SbpTableView } from './sbp-reports.api';

/** A cell a person asked "what is it made of" about. */
export interface SbpCellAsked {
  rowKey: string;
  colKey: string;
  value: number;
  title: string;
  text: string;
}

/**
 * The table of a report: the total on top, the rows — grouped under their first cut when subtotals are on — and
 * for every column of the table its values side by side. A number is a button: it tells what it is made of. The
 * table can take the whole window; the same button or Escape brings it back.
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

  readonly spec = input.required<SbpReportSpec>();
  readonly table = input<SbpTableView | null>(null);
  readonly name = input('');
  readonly hasLoads = input(true);
  readonly busy = input(false);

  readonly asked = output<SbpCellAsked>();

  protected readonly full = signal(false);

  protected readonly counted = computed(() => {
    const table = this.table();
    return table && !table.error ? table : null;
  });
  protected readonly rows = computed<SbpTableRow[]>(() => {
    const table = this.counted();
    return table ? arrangeRows(table, this.spec()) : [];
  });
  protected readonly tints = computed(() => {
    const table = this.counted();
    return table ? columnTints(table) : [];
  });
  /** How many columns the labels of the rows take. */
  protected readonly labelSpan = computed(() => Math.max(1, this.spec().rows.length));
  protected readonly lang = computed(() => this.i18n.currentLang());

  /** Why there is no table yet, in words. */
  protected readonly why = computed(() => {
    if (!this.hasLoads()) return 'sbp.reports.ui.why.no_loads';
    const error = this.table()?.error;
    return error ? `sbp.reports.ui.why.${error}` : 'sbp.reports.ui.why.start';
  });

  protected cell(row: SbpTableRow, col: number, value: number): string {
    return formatCell(this.spec().values[value], row.line.cells[col]?.[value] ?? null, this.lang());
  }

  protected isRatio(value: number): boolean {
    return this.spec().values[value]?.t === 'ratio';
  }

  protected isZero(row: SbpTableRow, col: number, value: number): boolean {
    return row.line.cells[col]?.[value] === 0;
  }

  protected colLabel(col: number): string {
    const table = this.counted();
    const label = table?.cols[col]?.label ?? '';
    return label || (this.spec().cols.length ? this.i18n.translate('sbp.reports.total') : '');
  }

  protected ask(row: SbpTableRow, col: number, value: number): void {
    const table = this.counted();
    if (!table) return;
    const title = cellTitle(row, table.cols[col].label, this.i18n.translate('sbp.reports.total'));
    this.asked.emit({
      rowKey: row.line.key,
      colKey: table.cols[col].key,
      value,
      title,
      text: this.cell(row, col, value),
    });
  }

  protected toggleFull(): void {
    this.full.update((on) => !on);
  }

  @HostListener('document:keydown.escape')
  protected leaveFull(): void {
    if (this.full()) this.full.set(false);
  }
}
