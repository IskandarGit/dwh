import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { map } from 'rxjs';
import { ProblemDetail } from '@core/models/common.models';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { PermissionService } from '@core/services/permission.service';
import { SMTAlertComponent } from '@shared/ui-kit/components/alert';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { UiPageHeaderComponent } from '@shared/ui/ui-page-header.component';
import { SbpRefItem, SbpRefsApiService } from '../sbp-refs.api';
import { SbpRefsStore } from '../sbp-refs.store';
import { problemLines } from './sbp-ref-draft';

/** Every reference book in use, and the archive: a book is never deleted, it is returned from here. */
@Component({
  selector: 'app-sbp-refs-list',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [DatePipe, RouterLink, TranslatePipe, UiPageHeaderComponent, SMTAlertComponent, SMTButtonComponent],
  templateUrl: './refs-list.component.html',
  styleUrl: '../sbp.css',
})
export class SbpRefsListComponent {
  protected readonly store = inject(SbpRefsStore);
  private readonly api = inject(SbpRefsApiService);
  private readonly permissions = inject(PermissionService);
  private readonly i18n = inject(I18nService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly archived = signal<SbpRefItem[]>([]);
  protected readonly notice = signal<{ tone: 'success' | 'warning' | 'danger'; text: string } | null>(null);
  protected readonly canCreate = computed(() => this.permissions.canCreate('sbp.refs'));
  protected readonly canArchive = computed(() => this.permissions.hasPermission('sbp.refs', 'archive'));

  protected readonly archivedNotice = computed(() => {
    const name = this.justArchived();
    return name ? this.i18n.translate('sbp.ref.archived_done', { name }) : null;
  });

  /** The name of the book that was just archived: the page it was archived from sends the person here. */
  private readonly justArchived = toSignal(
    inject(ActivatedRoute).queryParamMap.pipe(map((params) => params.get('archived'))),
    { initialValue: null },
  );

  constructor() {
    this.store.reload();
    this.loadArchived();
  }

  protected restore(item: SbpRefItem): void {
    this.api
      .restore(item.id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.notice.set({ tone: 'success', text: this.i18n.translate('sbp.ref.restored', { name: item.name }) });
          this.store.reload();
          this.loadArchived();
        },
        error: (problem: ProblemDetail) => this.notice.set({ tone: 'warning', text: problemLines(problem).join('; ') }),
      });
  }

  private loadArchived(): void {
    this.api
      .list(true)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (items) => this.archived.set(items),
        error: (problem: ProblemDetail) => this.notice.set({ tone: 'danger', text: problemLines(problem).join('; ') }),
      });
  }
}
