import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { ProblemDetail } from '@core/models/common.models';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { PermissionService } from '@core/services/permission.service';
import { SMTAlertComponent } from '@shared/ui-kit/components/alert';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMTDialogComponent, SMTDialogContentDirective } from '@shared/ui-kit/components/modal';
import { UiPageHeaderComponent } from '@shared/ui/ui-page-header.component';
import { problemLines } from '../refs/sbp-ref-draft';
import { SbpLoadItem, SbpLoadsApiService, SbpOriginKind } from '../sbp-loads.api';
import {
  SbpDataBadge,
  SbpDataText,
  dataBadges,
  dataTiles,
  keyText,
  originQuery,
  periodText,
  whenLoaded,
} from './sbp-data';

/**
 * The "data" screen: the loads of data files with the counts of their rows — read, loaded, not loaded — what the
 * whole file belongs to, where its period comes from and how its sums stand against the total of the file. From
 * here a load is opened, removed, replaced by a corrected file or continued by a file for a new period. The files
 * whose rows are not loaded yet are listed apart, as unfinished.
 */
@Component({
  selector: 'app-sbp-data-list',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    DatePipe,
    RouterLink,
    TranslatePipe,
    UiPageHeaderComponent,
    SMTAlertComponent,
    SMTButtonComponent,
    SMTDialogComponent,
    SMTDialogContentDirective,
  ],
  templateUrl: './data-list.component.html',
  styleUrl: '../sbp.css',
})
export class SbpDataListComponent {
  private readonly api = inject(SbpLoadsApiService);
  private readonly permissions = inject(PermissionService);
  private readonly i18n = inject(I18nService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly items = signal<SbpLoadItem[]>([]);
  protected readonly loaded = signal(false);
  protected readonly errors = signal<string[]>([]);
  /** The load a person asked to remove: the question is on the screen. */
  protected readonly removing = signal<SbpLoadItem | null>(null);

  protected readonly canEdit = computed(() => this.permissions.hasPermission('sbp.loads', 'edit'));
  protected readonly drafts = computed(() => this.items().filter((item) => item.status === 'draft'));
  protected readonly loads = computed(() => this.items().filter((item) => item.status !== 'draft'));
  protected readonly tiles = computed(() => dataTiles(this.loads()));

  protected readonly removeQuestion = computed(() => {
    const item = this.removing();
    if (!item) return '';
    return item.status === 'draft'
      ? this.i18n.translate('sbp.data.delete_confirm', { name: item.fileName })
      : this.i18n.translate('sbp.data.delete_loaded_confirm', { name: item.fileName, sheet: item.sheet ?? '' });
  });

  constructor() {
    this.reload();
  }

  protected when(item: SbpLoadItem): string {
    return whenLoaded(item);
  }

  protected keys(item: SbpLoadItem): string[] {
    return (item.keys ?? []).map((key) => this.text(keyText(key)));
  }

  protected period(item: SbpLoadItem): string {
    const text = periodText(item.periodSource, item.periodName);
    return text ? this.text(text) : '';
  }

  protected badges(item: SbpLoadItem): SbpDataBadge[] {
    return dataBadges(item);
  }

  protected text(part: SbpDataText): string {
    return this.i18n.translate(part.key, part.args);
  }

  /** A count as the language of the reader writes it: "1 883". */
  protected num(value: number): string {
    return new Intl.NumberFormat(this.i18n.currentLang()).format(value);
  }

  /** The address of the wizard that brings a file for this load. */
  protected bring(kind: SbpOriginKind, item: SbpLoadItem): Record<string, number> {
    return originQuery(kind, item.id);
  }

  protected originText(item: SbpLoadItem): string {
    const origin = item.origin;
    return origin ? this.i18n.translate(`sbp.data.origin.${origin.kind}`, { name: origin.fileName }) : '';
  }

  protected askRemove(item: SbpLoadItem): void {
    this.removing.set(item);
  }

  protected answer(yes: boolean): void {
    const item = this.removing();
    this.removing.set(null);
    if (!yes || !item) return;
    this.api
      .delete(item.id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => this.reload(),
        error: (problem: ProblemDetail) => this.errors.set(problemLines(problem)),
      });
  }

  private reload(): void {
    this.api
      .list()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (items) => {
          this.items.set(items);
          this.loaded.set(true);
          this.errors.set([]);
        },
        error: (problem: ProblemDetail) => this.errors.set(problemLines(problem)),
      });
  }
}
