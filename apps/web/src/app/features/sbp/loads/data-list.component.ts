import { DatePipe } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Signal,
  TemplateRef,
  computed,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { ProblemDetail } from '@core/models/common.models';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { PermissionService } from '@core/services/permission.service';
import { SMTAlertComponent } from '@shared/ui-kit/components/alert';
import { SMTBadgeComponent, TBadgeVariant } from '@shared/ui-kit/components/badge/badge.component';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMTModalService } from '@shared/ui-kit/components/modal';
import { ColumnInfo, TableConfig } from '@shared/ui-kit/components/table/table.types';
import { UiKpiCardComponent } from '@shared/ui/ui-kpi-card.component';
import { UiLocalTableComponent } from '@shared/ui/ui-local-table.component';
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
/** The width of the table of loads in pixels when its columns stand at their narrow widths; from it on they share. */
const TABLE_WIDTH = 905;

@Component({
  selector: 'app-sbp-data-list',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    DatePipe,
    RouterLink,
    TranslatePipe,
    UiPageHeaderComponent,
    UiKpiCardComponent,
    UiLocalTableComponent,
    SMTAlertComponent,
    SMTBadgeComponent,
    SMTButtonComponent,
  ],
  templateUrl: './data-list.component.html',
  styleUrl: '../sbp.css',
  // A block of its own: the width of the place for the table is measured on it.
  host: { style: 'display: block' },
})
export class SbpDataListComponent {
  private readonly api = inject(SbpLoadsApiService);
  private readonly permissions = inject(PermissionService);
  private readonly i18n = inject(I18nService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly modal = inject(SMTModalService);

  private readonly fileCell = viewChild.required<TemplateRef<unknown>>('fileCell');
  private readonly keysCell = viewChild.required<TemplateRef<unknown>>('keysCell');
  private readonly rowsCell = viewChild.required<TemplateRef<unknown>>('rowsCell');
  private readonly periodCell = viewChild.required<TemplateRef<unknown>>('periodCell');
  private readonly checkCell = viewChild.required<TemplateRef<unknown>>('checkCell');
  private readonly actionsCell = viewChild.required<TemplateRef<unknown>>('actionsCell');
  private readonly draftFileCell = viewChild.required<TemplateRef<unknown>>('draftFileCell');
  private readonly draftChangedCell = viewChild.required<TemplateRef<unknown>>('draftChangedCell');
  private readonly draftActionsCell = viewChild.required<TemplateRef<unknown>>('draftActionsCell');

  protected readonly items = signal<SbpLoadItem[]>([]);
  protected readonly loaded = signal(false);
  protected readonly errors = signal<string[]>([]);

  /** There is room for the table of loads to stand whole. */
  protected readonly wide = signal(true);

  protected readonly canEdit = computed(() => this.permissions.hasPermission('sbp.loads', 'edit'));
  protected readonly drafts = computed(() => this.items().filter((item) => item.status === 'draft'));
  protected readonly loads = computed(() => this.items().filter((item) => item.status !== 'draft'));
  protected readonly tiles = computed(() => dataTiles(this.loads()));

  /** The loaded loads, as the table of the kit shows them. */
  protected readonly config = computed<TableConfig<SbpLoadItem>>(() => ({
    trackBy: (_index, item) => item.id,
    ariaLabel: this.i18n.translate('sbp.nav.data'),
    layout: 'fit',
    columns: {
      // Where the table has room the columns share its whole width: nothing is left empty at the right and the
      // mark of the check is not cut; the buttons of a row stand in one line once the screen is wide enough for
      // it, and in two lines before that. Where the table has no room (a tablet) every column keeps a width in
      // pixels and the table scrolls sideways instead of squeezing its columns to a few letters a line.
      file: { ...this.column('sbp.data.col.file', this.fileCell), width: this.width('17%', '190px') },
      belongs: { ...this.column('sbp.data.col.belongs', this.keysCell), width: this.width('12%', '130px') },
      rows: { ...this.column('sbp.data.col.rows', this.rowsCell), width: this.width('13%', '135px') },
      period: { ...this.column('sbp.data.col.period', this.periodCell), width: this.width('11%', '125px') },
      check: { ...this.column('sbp.data.col.check', this.checkCell), width: this.width('17%', '125px') },
      actions: {
        ...this.column('sbp.struct.col.actions', this.actionsCell),
        width: this.width('30%', '200px'),
        align: 'right',
      },
    },
    columnsOrder: ['file', 'belongs', 'rows', 'period', 'check', 'actions'],
  }));

  /** The files whose rows are not loaded yet. */
  protected readonly draftsConfig = computed<TableConfig<SbpLoadItem>>(() => ({
    trackBy: (_index, item) => item.id,
    ariaLabel: this.i18n.translate('sbp.data.drafts_title'),
    layout: 'fit',
    columns: {
      file: this.column('sbp.data.col.file', this.draftFileCell),
      changed: { ...this.column('sbp.data.col.changed', this.draftChangedCell), width: '180px' },
      actions: {
        ...this.column('sbp.struct.col.actions', this.draftActionsCell),
        width: '260px',
        align: 'right',
      },
    },
    columnsOrder: ['file', 'changed', 'actions'],
  }));

  constructor() {
    this.reload();
    if (typeof ResizeObserver !== 'function') return;
    // The place for the table, not the window: the side menu may be folded or open.
    const place = new ResizeObserver(([entry]) => this.wide.set(entry.contentRect.width >= TABLE_WIDTH));
    place.observe(inject<ElementRef<HTMLElement>>(ElementRef).nativeElement);
    this.destroyRef.onDestroy(() => place.disconnect());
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

  /** The look of a mark of the check in the list. */
  protected badgeVariant(badge: SbpDataBadge): TBadgeVariant {
    return BADGE_VARIANTS[badge.tone];
  }

  /** Asks before removing a load; the confirmation of the kit. */
  protected askRemove(item: SbpLoadItem): void {
    const message =
      item.status === 'draft'
        ? this.i18n.translate('sbp.data.delete_confirm', { name: item.fileName })
        : this.i18n.translate('sbp.data.delete_loaded_confirm', { name: item.fileName, sheet: item.sheet ?? '' });
    this.modal
      .confirm({
        message,
        yesLabel: this.i18n.translate('common.delete'),
        noLabel: this.i18n.translate('common.cancel'),
        destructive: true,
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((yes) => {
        if (yes) this.remove(item);
      });
  }

  private remove(item: SbpLoadItem): void {
    this.api
      .delete(item.id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => this.reload(),
        error: (problem: ProblemDetail) => this.errors.set(problemLines(problem)),
      });
  }

  /** The width of a column: a share of the table on a wide screen, pixels on a narrow one. */
  private width(share: string, pixels: string): string {
    return this.wide() ? share : pixels;
  }

  private column(key: string, template: Signal<TemplateRef<unknown>>): ColumnInfo<SbpLoadItem> {
    return {
      header: { type: 'primitive', value: this.i18n.translate(key) },
      content: { type: 'templateRef', value: template },
    };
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

const BADGE_VARIANTS: Record<SbpDataBadge['tone'], TBadgeVariant> = {
  ok: 'success',
  warn: 'warning',
  err: 'error',
  plain: 'gray',
};
