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
import { SbpLoadItem, SbpLoadsApiService } from '../sbp-loads.api';

/**
 * The "data" screen: the loads of data files and the button that brings a new file. Until the step that loads
 * the rows is built, there are no finished loads; the files brought so far are listed as unfinished.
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
  /** The unfinished load a person asked to remove: the question is on the screen. */
  protected readonly removing = signal<SbpLoadItem | null>(null);

  protected readonly canEdit = computed(() => this.permissions.hasPermission('sbp.loads', 'edit'));
  protected readonly drafts = computed(() => this.items().filter((item) => item.status === 'draft'));
  protected readonly loads = computed(() => this.items().filter((item) => item.status !== 'draft'));

  protected readonly removeQuestion = computed(() => {
    const item = this.removing();
    return item ? this.i18n.translate('sbp.data.delete_confirm', { name: item.fileName }) : '';
  });

  constructor() {
    this.reload();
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
