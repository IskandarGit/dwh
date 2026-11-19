import {
  ChangeDetectionStrategy,
  Component,
  Signal,
  TemplateRef,
  computed,
  inject,
  input,
  output,
  viewChild,
} from '@angular/core';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { ColumnInfo, TableConfig } from '@shared/ui-kit/components/table/table.types';
import { UiLocalTableComponent } from '@shared/ui/ui-local-table.component';
import { SbpCheckView, SbpRejectedRow } from '../sbp-loads.api';

/**
 * The rows of a sheet that are not loaded, one by one, under the tab "rows with errors" of the check: the number of
 * each row in the file, the values of its links and why it is left out — the first ones, with a button for all of
 * them. The whole list as an Excel file is handed over by the button beside the tabs.
 */
@Component({
  selector: 'app-sbp-check-rejected',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [TranslatePipe, SMTButtonComponent, UiLocalTableComponent],
  templateUrl: './check-rejected.component.html',
  styleUrl: '../sbp.css',
})
export class SbpCheckRejectedComponent {
  private readonly i18n = inject(I18nService);

  readonly check = input.required<SbpCheckView>();
  readonly disabled = input(false);
  /** A person asks for every row, not the first ones only. */
  readonly showAll = output<void>();

  private readonly rowCell = viewChild.required<TemplateRef<unknown>>('rowCell');
  private readonly keysCell = viewChild.required<TemplateRef<unknown>>('keysCell');
  private readonly whyCell = viewChild.required<TemplateRef<unknown>>('whyCell');

  /** The rows that are not loaded, as the table of the kit shows them. */
  protected readonly config = computed<TableConfig<SbpRejectedRow>>(() => ({
    trackBy: (_index, row) => row.rowNo,
    ariaLabel: this.i18n.translate('sbp.check.tab.rows'),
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

  private column(key: string, template: Signal<TemplateRef<unknown>>): ColumnInfo<SbpRejectedRow> {
    return {
      header: { type: 'primitive', value: this.i18n.translate(key) },
      content: { type: 'templateRef', value: template },
    };
  }
}
