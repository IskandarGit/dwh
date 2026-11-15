import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  TemplateRef,
  computed,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { filter } from 'rxjs';
import { ProblemDetail } from '@core/models/common.models';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { PermissionService } from '@core/services/permission.service';
import { SMTAlertComponent } from '@shared/ui-kit/components/alert';
import { SMTBadgeComponent } from '@shared/ui-kit/components/badge/badge.component';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMTCheckboxComponent } from '@shared/ui-kit/components/forms/checkbox';
import { SMTControlComponent } from '@shared/ui-kit/components/forms/control';
import { SMTDatePickerComponent } from '@shared/ui-kit/components/forms/date-picker';
import { SMTInputComponent } from '@shared/ui-kit/components/forms/input';
import { SMTSelectComponent } from '@shared/ui-kit/components/forms/select';
import { SMTModalService } from '@shared/ui-kit/components/modal';
import { UiLocalTableComponent } from '@shared/ui/ui-local-table.component';
import { UiPageHeaderComponent } from '@shared/ui/ui-page-header.component';
import { SbpCellValue, SbpColumn, SbpRef, SbpRefsApiService, SbpRow } from '../sbp-refs.api';
import { SbpRefsStore } from '../sbp-refs.store';
import { SbpRefImportComponent } from './ref-import.component';
import { SbpRefSetupComponent } from './ref-setup.component';
import { cellSelectOptions, rowsTableConfig } from './sbp-ref-rows';
import {
  SbpLinkOption as LinkOption,
  SbpNotice as Notice,
  SbpRowEdit as RowEdit,
  cellText,
  problemFields,
  problemLines,
  rowEditOf,
  rowRequest,
} from './sbp-ref-draft';

const PAGE_SIZE = 200;
const OPTIONS_LIMIT = 1000;

/**
 * The page of one reference book: its rows (search, adding, changing by a click, removing) and, behind
 * "Settings", its columns. Every check is the server's; the page shows what it answered.
 */
@Component({
  selector: 'app-sbp-ref-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    NgTemplateOutlet,
    RouterLink,
    TranslatePipe,
    UiPageHeaderComponent,
    UiLocalTableComponent,
    SMTButtonComponent,
    SMTAlertComponent,
    SMTBadgeComponent,
    SMTCheckboxComponent,
    SMTControlComponent,
    SMTDatePickerComponent,
    SMTInputComponent,
    SMTSelectComponent,
    SbpRefImportComponent,
    SbpRefSetupComponent,
  ],
  templateUrl: './ref-page.component.html',
  styleUrl: '../sbp.css',
})
export class SbpRefPageComponent {
  private readonly api = inject(SbpRefsApiService);
  private readonly store = inject(SbpRefsStore);
  private readonly permissions = inject(PermissionService);
  private readonly i18n = inject(I18nService);
  private readonly router = inject(Router);
  private readonly modal = inject(SMTModalService);
  private readonly destroyRef = inject(DestroyRef);

  private readonly codeCell = viewChild.required<TemplateRef<unknown>>('codeCell');

  protected readonly ref = signal<SbpRef | null>(null);
  protected readonly loadError = signal<string | null>(null);
  protected readonly rows = signal<SbpRow[]>([]);
  protected readonly total = signal(0);
  protected readonly hasMore = signal(false);
  protected readonly search = signal('');
  protected readonly rowEdit = signal<RowEdit | null>(null);
  protected readonly notice = signal<Notice | null>(null);
  protected readonly saving = signal(false);
  /** The rows of the books the link columns point at, by column id. */
  protected readonly linkOptions = signal<Record<string, LinkOption[]>>({});

  /** The load a person came from to add a code its file has: the way back to its check. */
  protected readonly fromLoad = signal<number | null>(null);

  protected readonly setupOpen = signal(false);

  protected readonly columns = computed<SbpColumn[]>(() => (this.ref()?.columns ?? []).filter((c) => !c.hidden));
  protected readonly canEdit = computed(
    () => this.permissions.hasPermission('sbp.refs', 'edit') && !this.ref()?.archived,
  );
  protected readonly canArchive = computed(
    () => this.permissions.hasPermission('sbp.refs', 'archive') && !this.ref()?.archived,
  );
  /** What the select of a "choice" or a link column offers, by column id. */
  protected readonly cellOptions = computed(() =>
    cellSelectOptions(this.columns(), this.linkOptions(), this.i18n.translate('sbp.rows.unnamed')),
  );

  /** The rows on the screen: the one being edited stands in the table with fields above the list. */
  protected readonly shownRows = computed(() => {
    const editing = this.rowEdit()?.rowId ?? null;
    return editing === null ? this.rows() : this.rows().filter((row) => row.id !== editing);
  });

  /** The rows as the table of the kit shows them: the code, the name and every own column of the book. */
  protected readonly rowsConfig = computed(() =>
    rowsTableConfig(
      this.columns(),
      (column, row) => this.cell(column, row),
      {
        title: this.i18n.translate('sbp.rows.title'),
        code: this.i18n.translate('sbp.struct.code'),
        name: this.i18n.translate('sbp.struct.name'),
      },
      this.codeCell,
    ),
  );

  private nextCursor: string | null = null;
  private refId = 0;
  /** Answers of an earlier search are dropped: only the last request fills the table. */
  private rowsRequest = 0;

  constructor() {
    const route = inject(ActivatedRoute);
    route.paramMap.pipe(takeUntilDestroyed()).subscribe((params) => {
      this.refId = Number(params.get('id'));
      this.reset();
      const query = route.snapshot.queryParamMap;
      const load = Number(query.get('fromLoad'));
      this.fromLoad.set(Number.isSafeInteger(load) && load > 0 ? load : null);
      this.loadRef(query.get('addRow') === '1', (query.get('code') ?? '').trim());
    });
    this.store.ensureLoaded();
  }

  protected cell(column: SbpColumn, row: SbpRow): string {
    return cellText(column, row, {
      yes: this.i18n.translate('sbp.common.yes'),
      no: this.i18n.translate('sbp.common.no'),
      missing: this.i18n.translate('sbp.rows.link_missing'),
      unnamed: this.i18n.translate('sbp.rows.unnamed'),
    });
  }

  protected onSearch(text: string): void {
    if (text === this.search()) return;
    this.search.set(text);
    this.loadRows(true);
  }

  protected loadMore(): void {
    this.loadRows(false);
  }

  // --- rows

  protected addRow(): void {
    this.notice.set(null);
    this.rowEdit.set(rowEditOf(null));
  }

  protected editRow(row: SbpRow): void {
    if (!this.canEdit() || this.rowEdit()) return;
    this.notice.set(null);
    this.rowEdit.set(rowEditOf(row));
  }

  protected cancelRow(): void {
    this.rowEdit.set(null);
  }

  protected setRowField(field: 'code' | 'name', event: Event): void {
    const value = (event.target as HTMLInputElement).value;
    this.rowEdit.update((edit) => (edit ? { ...edit, [field]: value } : edit));
  }

  protected setRowValue(column: SbpColumn, value: SbpCellValue): void {
    this.rowEdit.update((edit) => (edit ? { ...edit, vals: { ...edit.vals, [String(column.id)]: value } } : edit));
  }

  protected rowValue(column: SbpColumn): string {
    const value = this.rowEdit()?.vals[String(column.id)];
    return value === undefined || value === null ? '' : String(value);
  }

  protected rowChecked(column: SbpColumn): boolean {
    return this.rowEdit()?.vals[String(column.id)] === true;
  }

  protected saveRow(): void {
    const edit = this.rowEdit();
    if (!edit || this.saving()) return;
    const request = rowRequest(edit, this.columns());
    this.saving.set(true);
    const revision = this.rows().find((row) => row.id === edit.rowId)?.revision ?? null;
    const call =
      edit.rowId === null
        ? this.api.createRow(this.refId, request)
        : this.api.updateRow(this.refId, edit.rowId, request, revision);
    call.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (row) => {
        this.saving.set(false);
        this.rowEdit.set(null);
        this.notice.set({
          tone: 'success',
          text: this.i18n.translate('sbp.rows.saved', { code: row.code, name: row.name }),
        });
        this.afterRowsChanged();
      },
      error: (problem: ProblemDetail) => {
        this.saving.set(false);
        this.rowEdit.update((current) =>
          current ? { ...current, errors: problemLines(problem), fields: problemFields(problem) } : current,
        );
      },
    });
  }

  protected askDeleteRow(): void {
    const edit = this.rowEdit();
    if (!edit || edit.rowId === null) return;
    const rowId = edit.rowId;
    const text = this.i18n.translate('sbp.rows.delete_question', { code: edit.code, name: edit.name });
    this.ask(text, 'common.delete', true, () => this.deleteRow(rowId, edit.code));
  }

  /** "Settings" saved the name, the description or the columns. */
  protected onSetupSaved(saved: SbpRef): void {
    this.setupOpen.set(false);
    this.applyRef(saved);
    this.notice.set({ tone: 'success', text: this.i18n.translate('sbp.struct.saved') });
    this.store.reload();
    this.loadRows(true);
  }

  /** A role or the switch of roles changed: the book follows, the open columns draft stays as typed. */
  protected onRoles(ref: SbpRef): void {
    this.ref.set(ref);
  }

  /** A sheet was loaded: rows, the count in the header and maybe new columns. */
  protected onLoaded(ref: SbpRef): void {
    this.rowEdit.set(null);
    this.applyRef(ref);
    this.loadRows(true);
    this.store.reload();
  }

  protected askArchive(): void {
    const ref = this.ref();
    if (!ref) return;
    const text = this.i18n.translate('sbp.ref.archive_question', { name: ref.name, rows: ref.rowCount });
    this.ask(text, 'sbp.ref.archive', false, () => this.archive(ref));
  }

  /** A question before something that is not undone with one click: the confirmation of the kit. */
  private ask(message: string, yesKey: string, destructive: boolean, run: () => void): void {
    const labels = { yesLabel: this.i18n.translate(yesKey), noLabel: this.i18n.translate('common.cancel') };
    this.modal
      .confirm({ message, destructive, ...labels })
      .pipe(filter(Boolean), takeUntilDestroyed(this.destroyRef))
      .subscribe(run);
  }

  // --- loading and the calls behind the questions

  private deleteRow(rowId: number, code: string): void {
    this.api
      .deleteRow(this.refId, rowId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.rowEdit.set(null);
          this.notice.set({ tone: 'success', text: this.i18n.translate('sbp.rows.deleted', { code }) });
          this.afterRowsChanged();
        },
        error: (problem: ProblemDetail) => this.notice.set({ tone: 'warning', text: problemLines(problem).join('; ') }),
      });
  }

  private archive(ref: SbpRef): void {
    this.api
      .archive(ref.id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.store.reload();
          void this.router.navigate(['/sbp/refs'], { queryParams: { archived: ref.name } });
        },
        error: (problem: ProblemDetail) => this.notice.set({ tone: 'warning', text: problemLines(problem).join('; ') }),
      });
  }

  private reset(): void {
    this.ref.set(null);
    this.loadError.set(null);
    this.rows.set([]);
    this.total.set(0);
    this.hasMore.set(false);
    this.search.set('');
    this.rowEdit.set(null);
    this.notice.set(null);
    this.setupOpen.set(false);
    this.linkOptions.set({});
    this.nextCursor = null;
  }

  /** A new row with the code a file has: the person fills in the rest. */
  private addCode(code: string): void {
    this.rowEdit.set({ ...rowEditOf(null), code });
    this.notice.set({ tone: 'info', text: this.i18n.translate('sbp.check.add_hint', { code }) });
  }

  private loadRef(openNewRow: boolean, code = ''): void {
    this.api
      .get(this.refId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (ref) => {
          this.applyRef(ref);
          this.loadRows(true);
          if (openNewRow && this.canEdit()) this.addRow();
          if (openNewRow && code && this.canEdit()) this.addCode(code);
        },
        error: (problem: ProblemDetail) => this.loadError.set(problemLines(problem).join('; ')),
      });
  }

  private applyRef(ref: SbpRef): void {
    this.ref.set(ref);
    this.loadLinkOptions(ref);
  }

  /** The select of a link column offers the rows of the book it points at. */
  private loadLinkOptions(ref: SbpRef): void {
    for (const column of ref.columns) {
      if (column.hidden || column.type !== 'ref' || column.targetRefId === null) continue;
      this.api
        .rows(column.targetRefId, '', OPTIONS_LIMIT)
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe({
          next: (page) =>
            this.linkOptions.update((options) => ({
              ...options,
              [String(column.id)]: page.items.map((row) => ({ code: row.code, name: row.name })),
            })),
          error: (problem: ProblemDetail) =>
            this.notice.set({ tone: 'danger', text: problemLines(problem).join('; ') }),
        });
    }
  }

  private loadRows(fromStart: boolean): void {
    const request = ++this.rowsRequest;
    const cursor = fromStart ? null : this.nextCursor;
    this.api
      .rows(this.refId, this.search().trim(), PAGE_SIZE, cursor)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (page) => {
          if (request !== this.rowsRequest) return;
          this.rows.update((rows) => (fromStart ? page.items : [...rows, ...page.items]));
          this.total.set(page.totalEstimated ?? page.items.length);
          this.hasMore.set(page.hasMore);
          this.nextCursor = page.nextCursor;
        },
        error: (problem: ProblemDetail) => this.notice.set({ tone: 'danger', text: problemLines(problem).join('; ') }),
      });
  }

  /** After a row was saved or removed: the table, the count in the header and the link selects follow. */
  private afterRowsChanged(): void {
    this.loadRows(true);
    this.api
      .get(this.refId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (ref) => this.ref.set(ref),
        error: (problem: ProblemDetail) => this.notice.set({ tone: 'danger', text: problemLines(problem).join('; ') }),
      });
    this.store.reload();
  }
}
