import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable, Subject, catchError, of, switchMap, tap } from 'rxjs';
import { ProblemDetail } from '@core/models/common.models';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { PermissionService } from '@core/services/permission.service';
import { readStoredValue } from '@core/services/storage-keys';
import { SMTAlertComponent } from '@shared/ui-kit/components/alert';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMTDrawerService } from '@shared/ui-kit/components/drawer';
import { UiPageHeaderComponent } from '@shared/ui/ui-page-header.component';
import { isStale, problemLines } from '../refs/sbp-ref-draft';
import { SbpLoadsApiService } from '../sbp-loads.api';
import { SbpExplainData, SbpReportExplainComponent } from './report-explain.component';
import { SbpFieldPut, SbpReportFieldsComponent } from './report-fields.component';
import { SbpReportFormatBarComponent } from './report-format-bar.component';
import { SbpReportFormatComponent } from './report-format.component';
import { SbpReportItemSetupComponent } from './report-item-setup.component';
import { SbpReportSavedComponent } from './report-saved.component';
import { SbpDrop, SbpReorder, SbpReportShelvesComponent } from './report-shelves.component';
import { SbpKeyChosen, SbpPathChosen, SbpPeriodChosen, SbpReportSourcesComponent } from './report-sources.component';
import { SbpCellAsked, SbpReportTableComponent } from './report-table.component';
import { SbpReportDrag } from './sbp-report-drag';
import { SbpReportFormatStore } from './sbp-report-format.store';
import {
  SbpDraft,
  SbpSelected,
  addRatio,
  dropOnShelf,
  plainValues,
  removeItem,
  reorderItems,
  setPath,
  shownRevision,
  toggleField,
} from './sbp-report-state';
import { saveFile } from './sbp-report-view';
import {
  SbpItemView,
  SbpReportItem,
  SbpReportSpec,
  SbpReportsApiService,
  SbpSavedReport,
  SbpScreenView,
  emptySpec,
} from './sbp-reports.api';

/** The answer of the server that the counted report it was asked for is no longer kept. */
const GONE = 404;

/** Browser storage key of the choice to keep the fields and the shelves out of sight, and what it holds then. */
const BUILDER_KEY = 'smc_sbp_reports_builder';
const BUILDER_OFF = 'off';

/**
 * The "reports" screen: a person lays a report out of the fields — cuts, the period, measures — on the shelves
 * "rows", "columns", "values" and "filters", and the server counts the table from the loaded files and the
 * reference books at every change. Under the table every file tells how it took part; a number tells what it is
 * made of. A report is saved under a name, opened again, shared with roles and downloaded as Excel. The table is
 * shown in the format in force: one for all the reports of the organization, with what the report changes over it.
 */
@Component({
  selector: 'app-sbp-reports',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    TranslatePipe,
    UiPageHeaderComponent,
    SMTAlertComponent,
    SMTButtonComponent,
    SbpReportSavedComponent,
    SbpReportFieldsComponent,
    SbpReportShelvesComponent,
    SbpReportItemSetupComponent,
    SbpReportTableComponent,
    SbpReportSourcesComponent,
    SbpReportFormatBarComponent,
    SbpReportFormatComponent,
  ],
  providers: [SbpReportDrag, SbpReportFormatStore],
  templateUrl: './reports.component.html',
  styleUrls: ['../sbp.css', './sbp-reports.css'],
})
export class SbpReportsComponent {
  protected readonly formats = inject(SbpReportFormatStore);
  private readonly api = inject(SbpReportsApiService);
  private readonly loads = inject(SbpLoadsApiService);
  private readonly permissions = inject(PermissionService);
  private readonly i18n = inject(I18nService);
  private readonly drawer = inject(SMTDrawerService);
  private readonly destroyRef = inject(DestroyRef);

  private readonly savedBar = viewChild(SbpReportSavedComponent);

  protected readonly spec = signal<SbpReportSpec>(emptySpec());
  protected readonly selected = signal<SbpSelected | null>(null);
  protected readonly view = signal<SbpScreenView | null>(null);
  protected readonly reports = signal<SbpReportItem[]>([]);
  protected readonly active = signal<SbpSavedReport | null>(null);
  protected readonly busy = signal(false);
  protected readonly saving = signal(false);
  protected readonly exporting = signal(false);
  protected readonly errors = signal<string[]>([]);
  /** Moves on with every refused change of a load: the selects under the table show what the load holds. */
  protected readonly refused = signal(0);
  protected readonly saveError = signal('');
  protected readonly note = signal('');
  /** The fields and the shelves — the builder — are in sight; off — the table takes the whole width. */
  protected readonly builder = signal(readStoredValue(BUILDER_KEY) !== BUILDER_OFF);

  protected readonly canSave = computed(() => this.permissions.hasPermission('sbp.reports', 'edit'));
  protected readonly canShare = computed(() => this.permissions.hasPermission('md.settings', 'update'));
  protected readonly canEditLoads = computed(() => this.permissions.hasPermission('sbp.loads', 'edit'));
  protected readonly canRatio = computed(() => plainValues(this.spec()) >= 2);
  protected readonly canExport = computed(() => {
    const view = this.view();
    return !!view && !view.table.error && !this.busy();
  });

  /** The view of the chip whose setting is open; null — none is, or the answer of the server is older. */
  protected readonly selectedView = computed<SbpItemView | null>(() => {
    const selected = this.selected();
    const view = this.view();
    if (!selected || !view) return null;
    return view.shelves[selected.shelf][selected.i] ?? null;
  });

  private readonly asks = new Subject<SbpReportSpec>();

  constructor() {
    this.asks
      .pipe(
        tap(() => this.busy.set(true)),
        switchMap((spec) =>
          this.api.screen(spec, this.i18n.currentLang()).pipe(
            catchError((problem: ProblemDetail) => {
              this.errors.set(problemLines(problem));
              return of(null);
            }),
          ),
        ),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe((view) => {
        this.busy.set(false);
        if (!view) return;
        this.errors.set([]);
        this.view.set(view);
        this.spec.set(view.spec);
        const selected = this.selected();
        if (selected && !view.shelves[selected.shelf][selected.i]) this.selected.set(null);
      });
    this.count();
    this.reloadReports();
    // What a report changes over the format of the organization is its owner's to change, as the report is.
    this.formats.ownerIs(computed(() => this.canSave() && (this.active()?.mine ?? true)));
  }

  protected onPut(put: SbpFieldPut): void {
    const spec = toggleField(this.spec(), put.field, put.shelf);
    if (spec) this.apply({ spec, selected: null });
  }

  protected onRatio(): void {
    const spec = addRatio(this.spec());
    if (spec) this.apply({ spec, selected: { shelf: 'values', i: spec.values.length - 1 } });
  }

  /** Opens the setting of a chip; pressed on the open one — closes it. */
  protected onSetup(chip: SbpSelected): void {
    const selected = this.selected();
    this.selected.set(selected && selected.shelf === chip.shelf && selected.i === chip.i ? null : chip);
  }

  protected onRemove(chip: SbpSelected): void {
    const spec = removeItem(this.spec(), chip.shelf, chip.i);
    if (spec) this.apply({ spec, selected: null });
  }

  protected onReorder(change: SbpReorder): void {
    const draft = reorderItems(this.draft(), change.shelf, change.order);
    if (draft) this.apply(draft);
  }

  protected onDrop(drop: SbpDrop): void {
    const draft = dropOnShelf(this.draft(), drop.shelf, drop.dragged, drop.pos);
    if (draft) this.apply(draft);
  }

  protected onSubRows(subRows: boolean): void {
    this.apply({ spec: { ...this.spec(), subRows }, selected: this.selected() });
  }

  protected onSubCols(subCols: boolean): void {
    this.apply({ spec: { ...this.spec(), subCols }, selected: this.selected() });
  }

  protected onSpec(spec: SbpReportSpec): void {
    this.apply({ spec, selected: this.selected() });
  }

  protected onPath(path: SbpPathChosen): void {
    this.onSpec(setPath(this.spec(), path.dim, path.loadId, path.key));
  }

  /** The source of the period is a setting of the load itself: it is kept there, and the report is counted anew. */
  protected onPeriod(period: SbpPeriodChosen): void {
    this.loads.readAt(period.loadId, shownRevision(this.view(), period.loadId));
    this.changeLoad(this.loads.setPeriod(period.loadId, period.source, this.i18n.currentLang()));
  }

  /** What the whole file belongs to is a setting of the load itself too. */
  protected onKey(key: SbpKeyChosen): void {
    this.loads.readAt(key.loadId, shownRevision(this.view(), key.loadId));
    this.changeLoad(
      key.code === null
        ? this.loads.clearKey(key.loadId, key.bookId)
        : this.loads.setKey(key.loadId, key.bookId, key.code),
    );
  }

  /** Asks what a number of the table is made of and shows it in the side panel. */
  protected onAsked(cell: SbpCellAsked): void {
    this.api
      .explain(this.spec(), cell.rowKey, cell.colKey, cell.value, this.i18n.currentLang())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (view) => {
          const data: SbpExplainData = { title: cell.title, text: cell.text, view };
          this.drawer.open(SbpReportExplainComponent, {
            title: this.i18n.translate('sbp.reports.ui.explain.title'),
            width: '680px',
            closeOnBackdropClick: true,
            data,
          });
        },
        error: (problem: ProblemDetail) => this.errors.set(problemLines(problem)),
      });
  }

  protected onOpened(id: number): void {
    this.api
      .get(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (report) => {
          this.active.set(report);
          this.note.set('');
          this.formats.setReport(report.format);
          this.apply({ spec: report.spec, selected: null });
        },
        error: (problem: ProblemDetail) => {
          this.errors.set(problemLines(problem));
          this.reloadReports();
        },
      });
  }

  protected onSaved(name: string): void {
    this.saving.set(true);
    this.saveError.set('');
    this.api
      .save(name, this.spec(), this.formats.ownToSave())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (report) => {
          this.saving.set(false);
          this.active.set(report);
          this.savedBar()?.done();
          this.note.set(this.i18n.translate('sbp.reports.ui.saved_note', { name: report.name }));
          this.reloadReports();
        },
        error: (problem: ProblemDetail) => {
          this.saving.set(false);
          this.saveError.set(problemLines(problem).join('; '));
        },
      });
  }

  protected onRemoved(): void {
    const report = this.active();
    if (!report) return;
    this.api
      .delete(report.id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.active.set(null);
          this.note.set(this.i18n.translate('sbp.reports.ui.deleted_note', { name: report.name }));
          this.reloadReports();
        },
        error: (problem: ProblemDetail) => this.errors.set(problemLines(problem)),
      });
  }

  /** A new report: nothing on the shelves, nothing saved. */
  protected onCreated(): void {
    this.active.set(null);
    this.note.set('');
    this.formats.setReport(null);
    this.apply({ spec: emptySpec(), selected: null });
  }

  protected onShared(shared: boolean): void {
    const report = this.active();
    if (report) this.active.set({ ...report, shared });
    this.reloadReports();
  }

  /** Downloads the table; when the server no longer keeps the counted report, it is counted again first. */
  protected onExported(retry = true): void {
    const view = this.view();
    if (!view || view.table.error) return;
    const name = this.active()?.name ?? '';
    this.exporting.set(true);
    this.api
      .excel(view.token, name, this.formats.inForce())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (file) => {
          this.exporting.set(false);
          saveFile(file, (name || this.i18n.translate('sbp.reports.excel.file')) + '.xlsx');
        },
        error: (problem: ProblemDetail) => {
          this.exporting.set(false);
          if (retry && problem.status === GONE) {
            this.recount(() => this.onExported(false));
          } else {
            this.errors.set(problemLines(problem));
          }
        },
      });
  }

  /** The names of the values on the shelf, by their places: a ratio names its parts with them. */
  protected valueLabels(screen: SbpScreenView): string[] {
    return screen.shelves.values.map((value) => value.label);
  }

  /** Hides or shows the builder; the browser keeps the choice for the next visit, when it has where to. */
  protected toggleBuilder(): void {
    this.builder.update((on) => !on);
    if (typeof localStorage !== 'undefined') localStorage.setItem(BUILDER_KEY, this.builder() ? 'on' : BUILDER_OFF);
  }

  private draft(): SbpDraft {
    return { spec: this.spec(), selected: this.selected() };
  }

  /** Takes a changed layout and asks the server to count it. */
  private apply(draft: SbpDraft): void {
    this.spec.set(draft.spec);
    this.selected.set(draft.selected);
    this.count();
  }

  private count(): void {
    this.asks.next(this.spec());
  }

  /** Counts the report again and then does what waited for the count. */
  private recount(then: () => void): void {
    this.api
      .screen(this.spec(), this.i18n.currentLang())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (view) => {
          this.busy.set(false);
          this.view.set(view);
          then();
        },
        error: (problem: ProblemDetail) => (this.busy.set(false), this.errors.set(problemLines(problem))),
      });
  }

  private changeLoad(change: Observable<unknown>): void {
    this.busy.set(true);
    change.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => this.count(),
      error: (problem: ProblemDetail) => {
        this.errors.set(problemLines(problem));
        this.refused.update((turn) => turn + 1);
        if (!isStale(problem)) return this.busy.set(false);
        // Changed elsewhere: the screen stays busy while the report is counted anew with the new revision.
        this.recount(() => this.errors.set([this.i18n.translate('sbp.common.stale_refreshed')]));
      },
    });
  }

  private reloadReports(): void {
    this.api
      .list()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (page) => this.reports.set(page.items),
        error: (problem: ProblemDetail) => this.errors.set(problemLines(problem)),
      });
  }
}
