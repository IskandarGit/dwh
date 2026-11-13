import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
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
import { TranslatePipe } from '@core/services/i18n.service';
import { SMTAlertComponent } from '@shared/ui-kit/components/alert';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { UiPageHeaderComponent } from '@shared/ui/ui-page-header.component';
import { problemLines } from '../refs/sbp-ref-draft';
import { SbpLoad, SbpLoadsApiService, SbpSheetView } from '../sbp-loads.api';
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
  placeChanged,
} from './sbp-upload';

/** What the screen waits for: the file being read, the sheet being read, the header being applied. */
type Busy = 'file' | 'sheet' | 'header' | 'open';

/**
 * The wizard that loads a data file: the file with its sheet, where the header and the data are, what every column
 * holds, and the check with the loading itself. The server keeps the file as it came, the chosen sheet, the place
 * of the header and the columns, so the wizard can be left and opened again. Once the rows are loaded, only the
 * check stays open: the load cannot be set up anew.
 */
@Component({
  selector: 'app-sbp-upload',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    RouterLink,
    TranslatePipe,
    UiPageHeaderComponent,
    SMTAlertComponent,
    SMTButtonComponent,
    SbpUploadColumnsComponent,
    SbpUploadCheckComponent,
  ],
  templateUrl: './upload.component.html',
  styleUrl: '../sbp.css',
})
export class SbpUploadComponent {
  private readonly api = inject(SbpLoadsApiService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);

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
    this.run('file', this.api.create(file), (load) => {
      void this.router.navigate(['/sbp/data/upload', load.id], { replaceUrl: true });
      // The wizard holds one file: the one it held before is removed with its unfinished load.
      if (previous) this.removeReplaced(previous.id);
    });
  }

  protected onSheet(event: Event): void {
    const load = this.load();
    const sheet = (event.target as HTMLSelectElement).value;
    if (!load || !sheet || this.busy()) return;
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

  protected isLeft(column: number): boolean {
    const view = this.view();
    return !!view && leftOfHeader(view, column);
  }

  private open(id: number): void {
    this.run('open', this.api.get(id), (load) => {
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
      },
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
