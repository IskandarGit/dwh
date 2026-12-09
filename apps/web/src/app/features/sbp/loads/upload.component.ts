import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  Injector,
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
import { SMTDrawerService } from '@shared/ui-kit/components/drawer';
import { SMTDropdownButtonComponent, SMTMenuItem } from '@shared/ui-kit/components/dropdown-button';
import { SMTControlComponent } from '@shared/ui-kit/components/forms/control';
import { SMTSelectComponent, SMTSelectOption } from '@shared/ui-kit/components/forms/select';
import { SMTModalService } from '@shared/ui-kit/components/modal';
import { SMTProgressStep, SMTProgressStepperComponent } from '@shared/ui-kit/components/progress-stepper';
import { SMTTagComponent } from '@shared/ui-kit/components/tag';
import { SMTTooltipDirective } from '@shared/ui-kit/directives/tooltip/tooltip.directive';
import { UiPageHeaderComponent } from '@shared/ui/ui-page-header.component';
import { isStale, problemLines } from '../refs/sbp-ref-draft';
import { SbpLoad, SbpLoadOrigin, SbpLoadsApiService } from '../sbp-loads.api';
import { showStep } from '../sbp-steps';
import { SbpLoadCardComponent, SbpLoadCardData } from './load-card.component';
import { originOfQuery, originQuery } from './sbp-data';
import { SbpUploadCheckComponent } from './upload-check.component';
import { SbpUploadColumnsComponent } from './upload-columns.component';
import { SbpHeaderTyped, SbpUploadHeaderComponent } from './upload-header.component';
import {
  SBP_UPLOAD_CHECK,
  SBP_UPLOAD_STEPS,
  SbpUploadStep,
  canOpenHeaderStep,
  canOpenStep,
  headerIsSet,
  mayOpenLoad,
} from './sbp-upload';

/** What the screen waits for: the file being read, the sheet being read, the header being applied. */
type Busy = 'file' | 'sheet' | 'header' | 'open' | 'remove';

/** What the menu "actions" of a loaded load does. */
type MenuAction = 'period' | 'replace' | 'about' | 'remove';

/**
 * The wizard that loads a data file: the file with its sheet, where the header and the data are, what every column
 * holds, and the check with the loading itself. The server keeps the file as it came, the chosen sheet, the place
 * of the header and the columns, so the wizard can be left and opened again. The buttons of a step stand in the top
 * right corner, in the line of the title: back, on (at the last step — load the rows) and close. Once the rows are
 * loaded, only the check stays open and the load cannot be set up anew: the corner then holds the menu "actions" —
 * a file for a new period, a corrected file in place of this one, the card of the load, removing it. The wizard may
 * be opened for a loaded load to bring such a file: the new file is then set up as the old one was.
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
    SMTControlComponent,
    SMTDropdownButtonComponent,
    SMTSelectComponent,
    SMTProgressStepperComponent,
    SMTTagComponent,
    SMTTooltipDirective,
    SbpUploadHeaderComponent,
    SbpUploadColumnsComponent,
    SbpUploadCheckComponent,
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
  private readonly drawer = inject(SMTDrawerService);
  private readonly modal = inject(SMTModalService);

  private readonly check = viewChild(SbpUploadCheckComponent);

  protected readonly load = signal<SbpLoad | null>(null);
  protected readonly step = signal<SbpUploadStep>(1);
  protected readonly setupFor = signal<string | null>(null);
  protected readonly busy = signal<Busy | null>(null);
  protected readonly errors = signal<string[]>([]);
  /** The step of the columns says whether a person may go on from it. */
  protected readonly columnsReady = signal(false);
  /** The step of the check says whether the rows can be loaded. */
  protected readonly checkReady = signal(false);
  /** A part of the open step waits for the server (the cut of the sheet): the step is not left meanwhile. */
  protected readonly partBusy = signal(false);

  /** The step the bar shows; it follows the step of the wizard. */
  protected readonly shownStep = signal('1');
  /** The load the address asks to bring a file for, with its file name once the server told it. */
  private readonly asked = signal<SbpLoadOrigin | null>(null);

  protected readonly isLoaded = computed(() => this.load()?.status === 'loaded');

  protected readonly canOpenHeader = computed(() => canOpenHeaderStep(this.load()));
  protected readonly headerSet = computed(() => headerIsSet(this.load()));
  protected readonly canEdit = computed(() => this.permissions.hasPermission('sbp.loads', 'edit'));

  /** What the button "back" leads to, for its hint and its name. */
  protected readonly backLabel = computed(() =>
    this.step() === 1
      ? this.i18n.translate('sbp.upload.back')
      : this.i18n.translate('sbp.upload.back_to', { step: this.stepName(this.step() - 1) }),
  );
  /** What the button "on" does: leads to the next step, or loads the rows at the last one. */
  protected readonly nextLabel = computed(() =>
    this.step() === SBP_UPLOAD_CHECK
      ? this.i18n.translate('sbp.check.load')
      : this.i18n.translate('sbp.upload.next_to', { step: this.stepName(this.step() + 1) }),
  );
  /** The menu "actions" of a loaded load; a person who may only look sees its card alone. */
  protected readonly menu = computed<SMTMenuItem<MenuAction>[]>(() => {
    this.i18n.currentLang();
    const about: SMTMenuItem<MenuAction> = { id: 'about', label: this.i18n.translate('sbp.card.title') };
    if (!this.canEdit()) return [about];
    return [
      { id: 'period', label: this.i18n.translate('sbp.upload.menu.new_period') },
      { id: 'replace', label: this.i18n.translate('sbp.upload.menu.replace') },
      about,
      { id: 'remove', label: this.i18n.translate('sbp.upload.menu.remove'), danger: true, separated: true },
    ];
  });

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

  /** The place of the header a person typed on the second step goes to the server. */
  protected apply(place: SbpHeaderTyped): void {
    const load = this.load();
    if (load && !this.busy()) this.run('header', this.api.setHeader(load.id, place.firstCell, place.lastRow));
  }

  /** A refusal of a part of a step is shown with the refusals of the wizard. */
  protected onFailed(problem: ProblemDetail): void {
    this.errors.set(problemLines(problem));
    if (isStale(problem)) this.readAnew();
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
    if (!this.canOpen(step) || this.busy() || this.partBusy()) return;
    if (step !== 3) this.setupFor.set(null);
    this.step.set(step as SbpUploadStep);
    this.errors.set([]);
  }

  /** The check asks for the panel of a column: the step of the columns opens with it, and only then. */
  protected openColumn(letters: string): void {
    this.setupFor.set(letters);
    this.go(3);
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
    if (this.busy() || this.partBusy()) return true;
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

  /** The menu "actions" of a loaded load. */
  protected runMenu(action: MenuAction): void {
    const load = this.load();
    if (!load || this.busy()) return;
    if (action === 'period' || action === 'replace') {
      void this.router.navigate(['/sbp/data/upload'], { queryParams: originQuery(action, load.id) });
    } else if (action === 'about') {
      const data: SbpLoadCardData = { loadId: load.id };
      this.drawer
        .open(SbpLoadCardComponent, {
          title: this.i18n.translate('sbp.card.title'),
          width: '440px',
          closeOnBackdropClick: true,
          data,
        })
        .afterClosed()
        .pipe(takeUntilDestroyed(this.destroyRef))
        // What the file belongs to may have been changed in the panel: the check shows it anew.
        .subscribe(() => this.check()?.refresh());
    } else {
      this.askRemove(load);
    }
  }

  /** Asks before removing the load; the confirmation of the kit. Once removed — back to the list. */
  private askRemove(load: SbpLoad): void {
    this.modal
      .confirm({
        message: this.i18n.translate('sbp.data.delete_loaded_confirm', {
          name: load.fileName,
          sheet: load.sheet ?? '',
        }),
        yesLabel: this.i18n.translate('common.delete'),
        noLabel: this.i18n.translate('common.cancel'),
        destructive: true,
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((yes) => {
        if (!yes || this.busy()) return;
        this.busy.set('remove');
        this.api
          .delete(load.id)
          .pipe(takeUntilDestroyed(this.destroyRef))
          .subscribe({
            next: () => void this.router.navigate(['/sbp/data']),
            error: (problem: ProblemDetail) => {
              this.busy.set(null);
              this.errors.set(problemLines(problem));
            },
          });
      });
  }

  private stepName(step: number): string {
    const name = SBP_UPLOAD_STEPS[step - 1];
    return name ? this.i18n.translate(`sbp.upload.step.${name}`) : '';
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
        then?.(load);
      },
      error: (problem: ProblemDetail) => {
        this.busy.set(null);
        this.errors.set(problemLines(problem));
        if (isStale(problem)) this.readAnew();
      },
    });
  }

  /** The load was changed elsewhere: the screen reads it anew and keeps the refusal in view. */
  private readAnew(): void {
    const id = this.load()?.id;
    if (id === undefined) return;
    this.api
      .get(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (load) => {
          this.load.set(load);
          this.errors.set([this.i18n.translate('sbp.common.stale_refreshed')]);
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
}
