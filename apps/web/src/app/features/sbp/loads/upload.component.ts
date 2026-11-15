import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  Injector,
  Signal,
  TemplateRef,
  computed,
  effect,
  inject,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { Observable, map } from 'rxjs';
import { ProblemDetail } from '@core/models/common.models';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { PermissionService } from '@core/services/permission.service';
import { SMTAlertComponent } from '@shared/ui-kit/components/alert';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMTControlComponent } from '@shared/ui-kit/components/forms/control';
import { SMTInputComponent } from '@shared/ui-kit/components/forms/input';
import { SMTSelectComponent, SMTSelectOption } from '@shared/ui-kit/components/forms/select';
import { SMTProgressStep, SMTProgressStepperComponent } from '@shared/ui-kit/components/progress-stepper';
import { ColumnInfo, TableConfig } from '@shared/ui-kit/components/table/table.types';
import { SMTTagComponent } from '@shared/ui-kit/components/tag';
import { UiLocalTableComponent } from '@shared/ui/ui-local-table.component';
import { UiPageHeaderComponent } from '@shared/ui/ui-page-header.component';
import { isStale, problemLines, staleLines } from '../refs/sbp-ref-draft';
import { SbpLoad, SbpLoadOrigin, SbpLoadsApiService, SbpSheetColumn, SbpSheetView } from '../sbp-loads.api';
import { showStep } from '../sbp-steps';
import { SbpLoadCardComponent } from './load-card.component';
import { originOfQuery } from './sbp-data';
import { SbpUploadCheckComponent } from './upload-check.component';
import { SbpUploadColumnsComponent } from './upload-columns.component';
import {
  SBP_UPLOAD_CHECK,
  SBP_UPLOAD_STEPS,
  SbpUploadStep,
  canOpenHeaderStep,
  canOpenStep,
  headerIsSet,
  headerMoved,
  lastRowOf,
  leftOfHeader,
  mayOpenLoad,
  placeChanged,
} from './sbp-upload';

/** What the screen waits for: the file being read, the sheet being read, the header being applied. */
type Busy = 'file' | 'sheet' | 'header' | 'open';

/**
 * The wizard that loads a data file: the file with its sheet, where the header and the data are, what every column
 * holds, and the check with the loading itself. The server keeps the file as it came, the chosen sheet, the place
 * of the header and the columns, so the wizard can be left and opened again. Once the rows are loaded, only the
 * check stays open, with the card of the load above it: the load cannot be set up anew. The wizard may be opened
 * for a loaded load — to bring a corrected file in its place or a file for a new period: the new file is then set up
 * as the old one was.
 */
@Component({
  selector: 'app-sbp-upload',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    RouterLink,
    TranslatePipe,
    UiPageHeaderComponent,
    UiLocalTableComponent,
    SMTAlertComponent,
    SMTButtonComponent,
    SMTControlComponent,
    SMTInputComponent,
    SMTSelectComponent,
    SMTProgressStepperComponent,
    SMTTagComponent,
    SbpUploadColumnsComponent,
    SbpUploadCheckComponent,
    SbpLoadCardComponent,
  ],
  templateUrl: './upload.component.html',
  styleUrl: '../sbp.css',
})
export class SbpUploadComponent {
  private readonly api = inject(SbpLoadsApiService);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly permissions = inject(PermissionService);
  private readonly injector = inject(Injector);

  private readonly columnLettersCell = viewChild.required<TemplateRef<unknown>>('columnLettersCell');
  private readonly columnNameCell = viewChild.required<TemplateRef<unknown>>('columnNameCell');
  private readonly columnExamplesCell = viewChild.required<TemplateRef<unknown>>('columnExamplesCell');

  private readonly check = viewChild(SbpUploadCheckComponent);

  protected readonly load = signal<SbpLoad | null>(null);
  protected readonly step = signal<SbpUploadStep>(1);
  protected readonly busy = signal<Busy | null>(null);
  protected readonly errors = signal<string[]>([]);
  /** The first cell and the last row of the header as typed; applied with the button. */
  protected readonly firstCell = signal('');
  protected readonly lastRow = signal('');
  /** The step of the columns says whether a person may go on from it. */
  protected readonly columnsReady = signal(false);
  /** The step of the check says whether the rows can be loaded. */
  protected readonly checkReady = signal(false);

  /** The step the bar shows; it follows the step of the wizard. */
  protected readonly shownStep = signal('1');
  /** The load the address asks to bring a file for, with its file name once the server told it. */
  private readonly asked = signal<SbpLoadOrigin | null>(null);

  protected readonly isLoaded = computed(() => this.load()?.status === 'loaded');

  protected readonly view = computed<SbpSheetView | null>(() => this.load()?.sheetView ?? null);
  protected readonly canOpenHeader = computed(() => canOpenHeaderStep(this.load()));
  protected readonly headerSet = computed(() => headerIsSet(this.load()));
  protected readonly moved = computed(() => {
    const view = this.view();
    return !!view && headerMoved(view);
  });
  protected readonly canApply = computed(
    () => !this.busy() && placeChanged(this.view()?.header ?? null, this.firstCell(), this.lastRow()),
  );

  /** What the file is brought for, in words; empty — a file of its own, or its rows are already loaded. */
  protected readonly originText = computed(() => {
    const load = this.load();
    if (load?.status === 'loaded') return '';
    const origin = load ? (load.origin ?? null) : this.asked();
    return origin ? this.i18n.translate(`sbp.data.origin.${origin.kind}`, { name: origin.fileName }) : '';
  });

  /** The steps as the step bar of the kit shows them: the ones behind are marked done. */
  protected readonly stepItems = computed<SMTProgressStep[]>(() => {
    this.i18n.currentLang();
    const current = this.step();
    return SBP_UPLOAD_STEPS.map((name, index) => ({
      id: String(index + 1),
      label: this.i18n.translate(`sbp.upload.step.${name}`),
      status: index + 1 < current ? ('complete' as const) : undefined,
    }));
  });

  /** The columns the header of the sheet names, as the table of the kit shows them. */
  protected readonly columnsConfig = computed<TableConfig<SbpSheetColumn>>(() => ({
    trackBy: (_index, column) => column.index,
    ariaLabel: this.i18n.translate('sbp.upload.step.columns'),
    layout: 'fit',
    columns: {
      letters: { ...this.tableColumn('sbp.upload.col.letters', this.columnLettersCell), width: '110px' },
      name: this.tableColumn('sbp.upload.col.name', this.columnNameCell),
      examples: this.tableColumn('sbp.upload.col.examples', this.columnExamplesCell),
      filled: {
        header: { type: 'primitive', value: this.i18n.translate('sbp.upload.col.filled') },
        content: { type: 'primitive', value: (column) => column.filled },
        width: '180px',
        align: 'right',
      },
    },
    columnsOrder: ['letters', 'name', 'examples', 'filled'],
  }));

  protected readonly sheetOptions = computed<SMTSelectOption<string>[]>(() =>
    (this.load()?.sheets ?? []).map((name) => ({ id: name, label: name })),
  );

  protected readonly steps = SBP_UPLOAD_STEPS;
  protected readonly checkStep = SBP_UPLOAD_CHECK;

  /** The address asks for the step of the check: a person comes back from a reference book. */
  private readonly wantsCheck = inject(ActivatedRoute).snapshot.queryParamMap.get('step') === 'check';

  /** The id of the load in the address; null — a new file is being brought. */
  private readonly routeId = toSignal(
    inject(ActivatedRoute).paramMap.pipe(
      map((params) => {
        const id = Number(params.get('id'));
        return Number.isSafeInteger(id) && id > 0 ? id : null;
      }),
    ),
    { initialValue: null },
  );

  constructor() {
    const query = inject(ActivatedRoute).snapshot.queryParamMap;
    const wanted = originOfQuery(query.get('replace'), query.get('period'));
    if (wanted) {
      // The name of the file of that load is asked for, so the screen says what the new file is brought for.
      this.api
        .get(wanted.id)
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe({
          next: (origin) => this.asked.set({ id: origin.id, kind: wanted.kind, fileName: origin.fileName }),
          error: (problem: ProblemDetail) => this.errors.set(problemLines(problem)),
        });
    }
    effect(() => this.shownStep.set(String(this.step())));
    // A load opened by its address (from the list of unfinished loads) is read from the server.
    effect(() => {
      const id = this.routeId();
      untracked(() => {
        if (id !== null && this.load()?.id !== id) this.open(id);
      });
    });
  }

  protected onFile(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0] ?? null;
    // The same file may be picked again after it was corrected in Excel.
    input.value = '';
    if (!file || this.busy()) return;
    const previous = this.load();
    // Another file picked in the wizard is brought for the same load as the one before it.
    const origin = previous ? (previous.origin ?? null) : this.asked();
    this.run('file', this.api.create(file, origin), (load) => {
      void this.router.navigate(['/sbp/data/upload', load.id], { replaceUrl: true });
      // The wizard holds one file: the one it held before is removed with its unfinished load.
      if (previous) this.removeReplaced(previous.id);
    });
  }

  protected onSheet(sheet: string | null): void {
    const load = this.load();
    if (!load || !sheet || sheet === load.sheet || this.busy()) return;
    this.run('sheet', this.api.chooseSheet(load.id, sheet));
  }

  protected setFirstCell(event: Event): void {
    this.firstCell.set((event.target as HTMLInputElement).value);
  }

  protected setLastRow(event: Event): void {
    this.lastRow.set((event.target as HTMLInputElement).value);
  }

  protected apply(): void {
    const load = this.load();
    if (!load || !this.canApply()) return;
    this.run('header', this.api.setHeader(load.id, this.firstCell().trim(), lastRowOf(this.lastRow())));
  }

  protected canOpen(step: number): boolean {
    return canOpenStep(this.load(), step);
  }

  /** A click on the step bar: the step opens when it may, otherwise the bar returns to the current one. */
  protected pickStep(id: string): void {
    this.go(Number(id));
    showStep(this.shownStep, id, () => String(this.step()), this.injector);
  }

  protected go(step: number): void {
    if (!this.canOpen(step) || this.busy()) return;
    this.step.set(step as SbpUploadStep);
    this.errors.set([]);
    this.showSavedPlace();
  }

  protected next(): void {
    if (this.step() === SBP_UPLOAD_CHECK) {
      this.check()?.loadRows();
    } else if (this.step() < 3 || this.columnsReady()) {
      this.go(this.step() + 1);
    }
  }

  protected back(): void {
    this.go(this.step() - 1);
  }

  protected nextDisabled(): boolean {
    if (this.busy()) return true;
    if (this.step() === 1) return !this.canOpenHeader();
    if (this.step() === 2) return !this.headerSet();
    return this.step() === 3 ? !this.columnsReady() : !this.checkReady();
  }

  /** The rows are loaded: the load is no longer a draft, and only the check stays open. */
  protected onLoaded(): void {
    const load = this.load();
    if (load) this.load.set({ ...load, status: 'loaded', sheetView: null });
    this.checkReady.set(false);
  }

  /** The load is removed from its card: back to the list. */
  protected onRemoved(): void {
    void this.router.navigate(['/sbp/data']);
  }

  protected isLeft(column: number): boolean {
    const view = this.view();
    return !!view && leftOfHeader(view, column);
  }

  private tableColumn(key: string, template: Signal<TemplateRef<unknown>>): ColumnInfo<SbpSheetColumn> {
    return {
      header: { type: 'primitive', value: this.i18n.translate(key) },
      content: { type: 'templateRef', value: template },
    };
  }

  private open(id: number): void {
    this.run('open', this.api.get(id), (load) => {
      if (!mayOpenLoad(load, this.permissions.hasPermission('sbp.loads', 'edit'))) {
        void this.router.navigate(['/sbp/data'], { replaceUrl: true });
        return;
      }
      if (load.status === 'loaded' || (this.wantsCheck && headerIsSet(load))) this.step.set(SBP_UPLOAD_CHECK);
      else if (canOpenHeaderStep(load)) this.step.set(2);
    });
  }

  /** Runs a call that answers the load; a refusal is shown in the words of the server and changes nothing. */
  private run(kind: Busy, call: Observable<SbpLoad>, then?: (load: SbpLoad) => void): void {
    this.busy.set(kind);
    this.errors.set([]);
    call.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (load) => {
        this.busy.set(null);
        this.load.set(load);
        this.showSavedPlace();
        then?.(load);
      },
      error: (problem: ProblemDetail) => {
        this.busy.set(null);
        this.errors.set(problemLines(problem));
        if (isStale(problem)) this.readAnew(problem);
      },
    });
  }

  /** The load was changed elsewhere: the screen reads it anew and keeps the refusal in view. */
  private readAnew(problem: ProblemDetail): void {
    const id = this.load()?.id;
    if (id === undefined) return;
    this.api
      .get(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (load) => {
          this.load.set(load);
          this.showSavedPlace();
          this.errors.set(staleLines(problem, this.i18n.translate('sbp.common.stale_refreshed')));
        },
        error: (again: ProblemDetail) => this.errors.set(problemLines(again)),
      });
  }

  private removeReplaced(id: number): void {
    this.api
      .delete(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({ error: (problem: ProblemDetail) => this.errors.set(problemLines(problem)) });
  }

  private showSavedPlace(): void {
    const header = this.view()?.header ?? null;
    this.firstCell.set(header?.firstCell ?? '');
    this.lastRow.set(header ? String(header.lastRow) : '');
  }
}
