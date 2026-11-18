import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  Signal,
  TemplateRef,
  computed,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ProblemDetail } from '@core/models/common.models';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { ColumnInfo, TableConfig } from '@shared/ui-kit/components/table/table.types';
import { UiLocalTableComponent } from '@shared/ui/ui-local-table.component';
import { saveFile } from '../reports/sbp-report-view';
import { SbpCheckView, SbpLoadsApiService, SbpRejectedRow } from '../sbp-loads.api';

/**
 * The rows of a sheet that are not loaded, under the check: the number of each row in the file, the values of its
 * links and why it is left out — the first ones, with a button for all of them and the whole list as an Excel file.
 */
@Component({
  selector: 'app-sbp-check-rejected',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [TranslatePipe, SMTButtonComponent, UiLocalTableComponent],
  templateUrl: './check-rejected.component.html',
  styleUrl: '../sbp.css',
})
export class SbpCheckRejectedComponent {
  private readonly api = inject(SbpLoadsApiService);
  private readonly i18n = inject(I18nService);
  private readonly destroyRef = inject(DestroyRef);

  readonly check = input.required<SbpCheckView>();
  /** The rows are not loaded yet. */
  readonly pre = input(true);
  readonly disabled = input(false);
  /** A person asks for every row, not the first ones only. */
  readonly showAll = output<void>();
  /** The list could not be handed over as a file. */
  readonly failed = output<ProblemDetail>();

  private readonly rowCell = viewChild.required<TemplateRef<unknown>>('rowCell');
  private readonly keysCell = viewChild.required<TemplateRef<unknown>>('keysCell');
  private readonly whyCell = viewChild.required<TemplateRef<unknown>>('whyCell');

  protected readonly saving = signal(false);

  /** The rows that are not loaded, as the table of the kit shows them. */
  protected readonly config = computed<TableConfig<SbpRejectedRow>>(() => ({
    trackBy: (_index, row) => row.rowNo,
    ariaLabel: this.i18n.translate('sbp.check.rejected.th.why'),
    layout: 'fit',
    columns: {
      row: { ...this.column('sbp.check.rejected.th.row', this.rowCell), width: '10%', align: 'right' },
      values: { ...this.column('sbp.check.rejected.th.values', this.keysCell), width: '30%' },
      why: { ...this.column('sbp.check.rejected.th.why', this.whyCell), width: '60%' },
    },
    columnsOrder: ['row', 'values', 'why'],
  }));

  protected keysText(keys: { letters: string; value: string | null }[]): string {
    return keys.map((key) => `${key.letters}: ${key.value ?? '—'}`).join(' · ');
  }

  protected download(): void {
    const view = this.check();
    if (this.saving() || this.disabled()) return;
    this.saving.set(true);
    this.api
      .rejected(view.loadId, this.i18n.currentLang())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (file) => {
          this.saving.set(false);
          const name = view.fileName.replace(/\.xlsx$/i, '');
          saveFile(file, this.i18n.translate('sbp.check.xlsx.file', { file: name }) + '.xlsx');
        },
        error: (problem: ProblemDetail) => {
          this.saving.set(false);
          this.failed.emit(problem);
        },
      });
  }

  private column(key: string, template: Signal<TemplateRef<unknown>>): ColumnInfo<SbpRejectedRow> {
    return {
      header: { type: 'primitive', value: this.i18n.translate(key) },
      content: { type: 'templateRef', value: template },
    };
  }
}
