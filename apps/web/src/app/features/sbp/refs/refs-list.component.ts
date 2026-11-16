import { DatePipe } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  Signal,
  TemplateRef,
  computed,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { map } from 'rxjs';
import { ProblemDetail } from '@core/models/common.models';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { PermissionService } from '@core/services/permission.service';
import { SMTAlertComponent } from '@shared/ui-kit/components/alert';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { TableConfig } from '@shared/ui-kit/components/table/table.types';
import { UiLocalTableComponent } from '@shared/ui/ui-local-table.component';
import { UiPageHeaderComponent } from '@shared/ui/ui-page-header.component';
import { SbpMergeResult, SbpRefItem, SbpRefsApiService } from '../sbp-refs.api';
import { SbpRefsStore } from '../sbp-refs.store';
import { SbpRefMergeComponent } from './ref-merge.component';
import { problemLines } from './sbp-ref-draft';

/**
 * Every reference book in use, and the archive: a book is never deleted, it is returned from here. Two books that
 * list the same things under different codes are made one from here, see {@link SbpRefMergeComponent}.
 */
@Component({
  selector: 'app-sbp-refs-list',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    DatePipe,
    RouterLink,
    TranslatePipe,
    UiPageHeaderComponent,
    UiLocalTableComponent,
    SMTAlertComponent,
    SMTButtonComponent,
    SbpRefMergeComponent,
  ],
  templateUrl: './refs-list.component.html',
  styleUrl: '../sbp.css',
})
export class SbpRefsListComponent {
  protected readonly store = inject(SbpRefsStore);
  private readonly api = inject(SbpRefsApiService);
  private readonly permissions = inject(PermissionService);
  private readonly i18n = inject(I18nService);
  private readonly destroyRef = inject(DestroyRef);

  private readonly nameCell = viewChild.required<TemplateRef<unknown>>('nameCell');
  private readonly descrCell = viewChild.required<TemplateRef<unknown>>('descrCell');
  private readonly changedCell = viewChild.required<TemplateRef<unknown>>('changedCell');
  private readonly archiveNameCell = viewChild.required<TemplateRef<unknown>>('archiveNameCell');
  private readonly archiveActionsCell = viewChild.required<TemplateRef<unknown>>('archiveActionsCell');

  protected readonly archived = signal<SbpRefItem[]>([]);
  protected readonly notice = signal<{ tone: 'success' | 'warning' | 'danger'; text: string } | null>(null);
  protected readonly mergeOpen = signal(false);

  protected readonly canCreate = computed(() => this.permissions.canCreate('sbp.refs'));
  protected readonly canArchive = computed(() => this.permissions.hasPermission('sbp.refs', 'archive'));

  protected readonly archivedNotice = computed(() => {
    const name = this.justArchived();
    return name ? this.i18n.translate('sbp.ref.archived_done', { name }) : null;
  });

  /** The books in use, as the table of the kit shows them. */
  protected readonly config = computed<TableConfig<SbpRefItem>>(() => ({
    trackBy: (_index, item) => item.id,
    ariaLabel: this.i18n.translate('sbp.nav.refs'),
    layout: 'fit',
    columns: {
      name: { header: this.header('sbp.refs.col.name'), content: cell(this.nameCell) },
      descr: { header: this.header('sbp.refs.col.descr'), content: cell(this.descrCell) },
      rows: {
        header: this.header('sbp.refs.col.rows'),
        content: { type: 'primitive', value: (item) => item.rowCount },
        width: '120px',
        align: 'right',
      },
      changed: { header: this.header('sbp.refs.col.changed'), content: cell(this.changedCell), width: '180px' },
    },
    columnsOrder: ['name', 'descr', 'rows', 'changed'],
  }));

  protected readonly archiveConfig = computed<TableConfig<SbpRefItem>>(() => ({
    trackBy: (_index, item) => item.id,
    ariaLabel: this.i18n.translate('sbp.refs.archive_title'),
    layout: 'fit',
    columns: {
      name: { header: this.header('sbp.refs.col.name'), content: cell(this.archiveNameCell) },
      rows: {
        header: this.header('sbp.refs.col.rows'),
        content: { type: 'primitive', value: (item) => item.rowCount },
        width: '120px',
        align: 'right',
      },
      changed: { header: this.header('sbp.refs.col.changed'), content: cell(this.changedCell), width: '180px' },
      actions: {
        header: this.header('sbp.struct.col.actions'),
        content: cell(this.archiveActionsCell),
        width: '200px',
        align: 'right',
      },
    },
    columnsOrder: ['name', 'rows', 'changed', 'actions'],
  }));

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

  /** Two books became one: the list and the archive are read anew, and the outcome is told in numbers. */
  protected onMerged(result: SbpMergeResult): void {
    this.mergeOpen.set(false);
    this.notice.set({
      tone: 'success',
      text: this.i18n.translate('sbp.merge.done', {
        name: result.ref.name,
        paired: result.paired,
        carried: result.carried,
        loads: result.usage.loads,
        reports: result.usage.reports,
      }),
    });
    this.store.reload();
    this.loadArchived();
  }

  private header(key: string): { type: 'primitive'; value: string } {
    return { type: 'primitive', value: this.i18n.translate(key) };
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

/** A cell of the table drawn by a template of the screen. */
function cell(template: Signal<TemplateRef<unknown>>): { type: 'templateRef'; value: Signal<TemplateRef<unknown>> } {
  return { type: 'templateRef', value: template };
}
