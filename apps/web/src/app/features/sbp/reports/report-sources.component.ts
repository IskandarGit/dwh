import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, input, output, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { SMTAlertComponent } from '@shared/ui-kit/components/alert';
import { SMTBadgeComponent } from '@shared/ui-kit/components/badge/badge.component';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMTSelectComponent, SMTSelectOption } from '@shared/ui-kit/components/forms/select';
import { whereText } from '../loads/sbp-data';
import { SbpLoadsApiService } from '../sbp-loads.api';
import { SbpText, sourceHint, totalText } from './sbp-report-view';
import { SbpDimLine, SbpSourceView, SbpSourcesView, SbpTableView } from './sbp-reports.api';

/** The way a load reaches a cut, chosen among several. */
export interface SbpPathChosen {
  dim: string;
  loadId: number;
  key: string;
}

/** Where the period of the rows of a load comes from. */
export interface SbpPeriodChosen {
  loadId: number;
  source: string;
}

/** What the whole file of a load belongs to in a book; `code` null — nothing, and the program sets none again. */
export interface SbpKeyChosen {
  loadId: number;
  bookId: number;
  code: string | null;
}

/**
 * "Where the data is from", under the table: every loaded file with how it took part in the report — by which
 * column or link it reached every cut, what the whole file belongs to where it has no such column, where its
 * period comes from, which of its periods a newer file took the place of, and how its sums stand against its total.
 * What did not fall into the rows of the report is told here too: a mark in the title, the list inside the card.
 */
@Component({
  selector: 'app-sbp-report-sources',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [DatePipe, TranslatePipe, SMTAlertComponent, SMTBadgeComponent, SMTButtonComponent, SMTSelectComponent],
  templateUrl: './report-sources.component.html',
  styleUrls: ['../sbp.css', './sbp-reports.css'],
})
export class SbpReportSourcesComponent {
  private readonly i18n = inject(I18nService);
  private readonly loads = inject(SbpLoadsApiService);
  private readonly destroyRef = inject(DestroyRef);

  readonly sources = input.required<SbpSourcesView>();
  readonly table = input<SbpTableView | null>(null);
  /** Whether a person may change the loads: what the whole file belongs to and the source of the period. */
  readonly canEdit = input(false);
  readonly busy = input(false);
  /** Moves on with every refused change of a load: its selects are drawn anew and show what the load holds. */
  readonly redraw = input(0);

  readonly path = output<SbpPathChosen>();
  readonly period = output<SbpPeriodChosen>();
  readonly key = output<SbpKeyChosen>();

  protected readonly open = signal(false);
  /** The key being chosen: "load:cut". */
  protected readonly editing = signal<string | null>(null);
  protected readonly keyOptions = signal<SMTSelectOption<string>[]>([]);
  protected readonly keyLoading = signal(false);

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

  /** Where the program found the row the whole file belongs to, in words. */
  protected auto(line: SbpDimLine): string {
    return (line.auto ?? []).map((where) => this.join([whereText(where)])).join(', ');
  }

  protected fits(line: SbpDimLine): string {
    return line.fits.map((fit) => `${fit.code} · ${fit.name}`).join('; ');
  }

  protected pathOptions(line: SbpDimLine): SMTSelectOption<string>[] {
    return line.paths.map((path) => ({ id: path.key, label: path.text }));
  }

  protected periodOptions(source: SbpSourceView): SMTSelectOption<string>[] {
    return (source.period?.options ?? []).map((option) => ({ id: option.value, label: option.text }));
  }

  protected editKey(source: SbpSourceView, line: SbpDimLine): string {
    return `${source.loadId}:${line.dim}`;
  }

  /** Opens the choice of the row the whole file belongs to: the rows of the book are read once it is asked for. */
  protected startEdit(source: SbpSourceView, line: SbpDimLine): void {
    this.editing.set(this.editKey(source, line));
    this.keyOptions.set(line.constCode ? [{ id: line.constCode, label: line.constLabel ?? line.constCode }] : []);
    this.keyLoading.set(true);
    this.loads
      .keyOptions(source.loadId, line.bookId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (rows) => {
          this.keyOptions.set(rows.map((row) => ({ id: row.code, label: `${row.code} · ${row.name}` })));
          this.keyLoading.set(false);
        },
        error: () => this.keyLoading.set(false),
      });
  }

  protected stopEdit(): void {
    this.editing.set(null);
  }

  protected onKey(source: SbpSourceView, line: SbpDimLine, code: string | null): void {
    if ((code ?? null) === (line.constCode ?? null)) return;
    this.editing.set(null);
    this.key.emit({ loadId: source.loadId, bookId: line.bookId, code: code || null });
  }

  protected onPath(source: SbpSourceView, line: SbpDimLine, key: string | null): void {
    if (key && key !== line.chosen) this.path.emit({ dim: line.dim, loadId: source.loadId, key });
  }

  protected onPeriod(source: SbpSourceView, value: string | null): void {
    if (value && value !== source.period?.selected) this.period.emit({ loadId: source.loadId, source: value });
  }

  private join(parts: SbpText[]): string {
    return parts.map((part) => this.i18n.translate(part.key, part.args)).join(' · ');
  }
}
