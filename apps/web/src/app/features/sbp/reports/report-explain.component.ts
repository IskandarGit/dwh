import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { SMT_DRAWER_DATA } from '@shared/ui-kit/components/drawer';
import { formatNumber } from './sbp-report-view';
import { SbpExplainPart, SbpExplainRow, SbpExplainView } from './sbp-reports.api';

/** What the side panel is opened with: the cell asked about and what the server says it is made of. */
export interface SbpExplainData {
  title: string;
  text: string;
  view: SbpExplainView;
}

/**
 * "What it is made of", a side panel: the rows of the files a number of the table is counted from — the file, the
 * sheet, the row, the column and the value; the first ones when there are many. A ratio lists both its parts.
 */
@Component({
  selector: 'app-sbp-report-explain',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [TranslatePipe],
  templateUrl: './report-explain.component.html',
  styleUrls: ['../sbp.css', './sbp-reports.css'],
})
export class SbpReportExplainComponent {
  private readonly i18n = inject(I18nService);

  protected readonly data = inject<SbpExplainData>(SMT_DRAWER_DATA);

  /** How many rows of data the cell is counted from, over all its parts. */
  protected readonly rows = computed(() => this.data.view.parts.reduce((sum, part) => sum + part.n, 0));

  protected value(row: SbpExplainRow): string {
    if (row.text !== null && row.text !== undefined) return row.text;
    return row.value === null || row.value === undefined ? '' : formatNumber(row.value, this.i18n.currentLang());
  }

  protected more(part: SbpExplainPart): number {
    return part.n - part.rows.length;
  }
}
