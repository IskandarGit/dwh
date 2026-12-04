import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { SMTAlertComponent } from '@shared/ui-kit/components/alert';
import { SMTBadgeComponent } from '@shared/ui-kit/components/badge/badge.component';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SbpText, sourceHint, totalText } from './sbp-report-view';
import { SbpSourceView, SbpSourcesView, SbpTableView } from './sbp-reports.api';

/**
 * "Where the data is from", under the table: every loaded file with how it took part in the report — by which
 * column or link it reached every field, where its period comes from, which of its periods a newer file took the
 * place of, and how its sums stand against its total. The card is for reading: what a file is tied to is set at
 * the file, on its page of links and in its card. What did not fall into the rows of the report is told here too:
 * a mark in the title, the list inside the card.
 */
@Component({
  selector: 'app-sbp-report-sources',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [DatePipe, TranslatePipe, SMTAlertComponent, SMTBadgeComponent, SMTButtonComponent],
  templateUrl: './report-sources.component.html',
  styleUrls: ['../sbp.css', './sbp-reports.css'],
})
export class SbpReportSourcesComponent {
  private readonly i18n = inject(I18nService);

  readonly sources = input.required<SbpSourcesView>();
  readonly table = input<SbpTableView | null>(null);

  protected readonly open = signal(false);

  protected readonly counted = computed(() => {
    const table = this.table();
    return table && !table.error ? table : null;
  });

  protected toggle(): void {
    this.open.update((on) => !on);
  }

  protected hint(source: SbpSourceView): string {
    return this.join(sourceHint(source, !!this.counted()));
  }

  protected total(source: SbpSourceView): string {
    const text = this.i18n.translate(totalText(source).key, totalText(source).args);
    const rejected = source.rejected
      ? ' · ' + this.i18n.translate('sbp.reports.ui.src.rejected', { n: source.rejected })
      : '';
    return this.i18n.translate('sbp.reports.ui.src.total', { text }) + rejected;
  }

  private join(parts: SbpText[]): string {
    return parts.map((part) => this.i18n.translate(part.key, part.args)).join(' · ');
  }
}
