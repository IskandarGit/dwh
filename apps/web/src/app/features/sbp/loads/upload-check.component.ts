import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable, map, tap } from 'rxjs';
import { ProblemDetail } from '@core/models/common.models';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { PermissionService } from '@core/services/permission.service';
import { ToastService } from '@core/services/toast.service';
import { SMTAlertComponent } from '@shared/ui-kit/components/alert';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMTControlComponent } from '@shared/ui-kit/components/forms/control';
import { SMTSelectComponent, SMTSelectOption } from '@shared/ui-kit/components/forms/select';
import { SMTTagComponent } from '@shared/ui-kit/components/tag';
import { SMTTooltipDirective } from '@shared/ui-kit/directives/tooltip/tooltip.directive';
import { isStale, problemLines } from '../refs/sbp-ref-draft';
import { SbpCheckView, SbpLoadCard, SbpLoadKey, SbpLoadsApiService, SbpPeriodOption } from '../sbp-loads.api';
import { SbpCheckErrorsComponent, SbpCheckFix } from './check-errors.component';
import { SbpCheckOutcomeComponent } from './check-outcome.component';
import { SbpMeasurePick, SbpMeasuresComponent } from './measures.component';
import { canLoad } from './sbp-check';
import { rowLabel } from './sbp-data';
import { SbpMeasures, measuresMatter, measuresOf } from './sbp-measures';

/**
 * The step "check and loading" of the wizard that loads a data file, and the same check of a load whose rows are
 * loaded. The server says how many rows are read, how many are loaded and which are not, each with its reason; a
 * person adds the missing codes to the books, makes a column a text or leaves it out, picks where the period comes
 * from and in which measure the numbers count — and loads the rows. Nothing of the check is kept: it is asked anew
 * after every change. From the top: what belongs to the whole sheet in one row of fields, then what has to be fixed
 * (only when there is something), and at the very bottom the outcome — a line per fate of the rows.
 */
@Component({
  selector: 'app-sbp-upload-check',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    TranslatePipe,
    SMTAlertComponent,
    SMTButtonComponent,
    SMTControlComponent,
    SMTSelectComponent,
    SMTTagComponent,
    SMTTooltipDirective,
    SbpMeasuresComponent,
    SbpCheckErrorsComponent,
    SbpCheckOutcomeComponent,
  ],
  templateUrl: './upload-check.component.html',
  styleUrl: '../sbp.css',
})
export class SbpUploadCheckComponent {
  private readonly api = inject(SbpLoadsApiService);
  private readonly i18n = inject(I18nService);
  private readonly permissions = inject(PermissionService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly toast = inject(ToastService);

  readonly loadId = input.required<number>();

  /** Whether the rows can be loaded now. */
  readonly ready = output<boolean>();
  /** The rows are loaded. */
  readonly done = output<SbpCheckView>();
  /** A person asks for the panel of a column, by its letters: it is of the step of the columns. */
  readonly setup = output<string>();

  protected readonly view = signal<SbpCheckView | null>(null);
  protected readonly busy = signal(false);
  protected readonly errors = signal<string[]>([]);
  /** Moves on with every refused change: the select of the period is drawn anew and shows what the load holds. */
  protected readonly redraw = signal(0);
  /** Every row that is not loaded is shown, not the first ones only. */
  protected readonly showAll = signal(false);
  /** The measures of the sheet: of the columns before the rows are loaded, of the card of the load after. */
  protected readonly measures = signal<SbpMeasures | null>(null);
  /** The card of a load whose rows are loaded: when it was loaded and what the whole file belongs to. */
  protected readonly card = signal<SbpLoadCard | null>(null);

  protected readonly pre = computed(() => this.view()?.status !== 'loaded');
  protected readonly canEdit = computed(() => this.permissions.hasPermission('sbp.loads', 'edit'));
  /** The measures are shown when a person has something to choose or to know of them. */
  protected readonly measuresShown = computed(() => {
    const measures = this.measures();
    return !!measures && measuresMatter(measures.lines, measures.options);
  });
  /** Where the period of the rows may come from. */
  protected readonly periodOptions = computed<SMTSelectOption<string>[]>(() => {
    this.i18n.currentLang();
    return (this.view()?.period.options ?? []).map((option) => ({
      id: option.source,
      label: this.periodText(option),
    }));
  });

  protected readonly conflictLetters = computed(() =>
    (this.view()?.conflicts ?? []).map((conflict) => conflict.letters.join(', ')).join('; '),
  );

  constructor() {
    effect(() => {
      const id = this.loadId();
      untracked(() => {
        this.showAll.set(false);
        this.measures.set(null);
        this.card.set(null);
        this.run(this.api.check(id, this.lang()), (view) => this.readSetup(view));
      });
    });
  }

  /** Reads the card anew: what the file belongs to was changed in the side panel of the load. */
  refresh(): void {
    const view = this.view();
    if (view && !this.busy()) this.readSetup(view);
  }

  /** Loads the rows; the wizard calls it from its head. */
  loadRows(): void {
    if (this.busy() || !canLoad(this.view())) return;
    const id = this.loadId();
    const loaded = (view: SbpCheckView): void => {
      this.toast.show(
        'success',
        this.i18n.translate('sbp.check.done', { file: view.fileName, sheet: view.sheet ?? '', n: view.loaded }),
      );
      this.readSetup(view);
      this.done.emit(view);
    };
    this.busy.set(true);
    this.errors.set([]);
    this.api
      .loadRows(id, this.lang())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (view) => {
          this.busy.set(false);
          this.view.set(view);
          this.ready.emit(canLoad(view));
          loaded(view);
        },
        error: (problem: ProblemDetail) => {
          this.busy.set(false);
          // The rows are in already: the answer to the first press was lost on the way. The person is shown
          // the outcome, not a refusal.
          if (problem.messageKey === 'error.sbp.load_already_loaded') {
            this.run(this.api.check(id, this.lang()), loaded);
            return;
          }
          this.errors.set(problemLines(problem));
          this.ready.emit(canLoad(this.view()));
          // Another person changed the columns after this check was read: the rows are not loaded by what the
          // person did not see — the check is read anew.
          if (isStale(problem)) this.readAnew();
        },
      });
  }

  protected recheck(): void {
    if (this.busy()) return;
    // A check that was blocked at first read no measures: they are read once the check comes.
    this.run(this.api.check(this.loadId(), this.lang(), this.showAll()), (view) => {
      if (!this.measures()) this.readSetup(view);
    });
  }

  protected periodText(option: SbpPeriodOption): string {
    if (option.source === 'header' || option.source === 'load') {
      return this.i18n.translate(`sbp.check.period.${option.source}`);
    }
    return this.i18n.translate('sbp.check.period.column', { letters: option.source, name: option.name ?? '' });
  }

  protected onPeriod(source: string | null): void {
    if (this.busy() || !source || source === this.view()?.period.selected) return;
    this.showAll.set(false);
    this.run(this.api.setPeriod(this.loadId(), source, this.lang()));
  }

  /** A link reports do not need: the column becomes a text, and its rows are loaded, or it is left out. */
  protected fix({ letters, how }: SbpCheckFix): void {
    if (how === 'setup') {
      this.setup.emit(letters);
      return;
    }
    this.changeColumn(how === 'text' ? { letters, role: 'text' } : { letters, hidden: true });
  }

  protected keyLabel(key: SbpLoadKey): string {
    return this.i18n.translate('sbp.data.key', { book: key.bookName, row: rowLabel(key.code, key.name) });
  }

  /** The measure a person chose: of the columns before the rows are loaded, of the load after. */
  protected onMeasure(pick: SbpMeasurePick): void {
    if (this.busy()) return;
    const id = this.loadId();
    this.busy.set(true);
    this.errors.set([]);
    const call: Observable<SbpMeasures> = this.pre()
      ? this.api.changeColumns(id, [{ letters: pick.letters, measure: pick.measure }]).pipe(map(measuresOf))
      : this.api.setMeasure(id, pick.letters, pick.measure).pipe(
          tap((card) => this.card.set(card)),
          map(measuresOf),
        );
    call.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (measures) => {
        this.busy.set(false);
        this.measures.set(measures);
      },
      error: (problem: ProblemDetail) => {
        this.busy.set(false);
        this.errors.set(problemLines(problem));
        if (isStale(problem)) this.readAnew();
      },
    });
  }

  protected allRejected(): void {
    if (this.busy()) return;
    this.showAll.set(true);
    this.run(this.api.check(this.loadId(), this.lang(), true));
  }

  /** A refusal of what stands under the check is shown with the refusals of the check. */
  protected onFailed(problem: ProblemDetail): void {
    this.errors.set(problemLines(problem));
  }

  private changeColumn(change: { letters: string; role?: string; hidden?: boolean }): void {
    if (this.busy()) return;
    const id = this.loadId();
    this.busy.set(true);
    this.errors.set([]);
    this.api
      .changeColumns(id, [change])
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.busy.set(false);
          this.showAll.set(false);
          this.run(this.api.check(id, this.lang()));
        },
        error: (problem: ProblemDetail) => {
          this.busy.set(false);
          this.errors.set(problemLines(problem));
          if (isStale(problem)) this.readAnew();
        },
      });
  }

  /** The load was changed elsewhere: the check is read anew and the refusal stays in view. */
  private readAnew(): void {
    this.api
      .check(this.loadId(), this.lang())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (view) => {
          this.view.set(view);
          this.ready.emit(canLoad(view));
          this.errors.set([this.i18n.translate('sbp.common.stale_refreshed')]);
        },
        error: (again: ProblemDetail) => this.errors.set(problemLines(again)),
      });
  }

  /**
   * Reads what the row of fields shows beside the period: the measures of the columns while the load is set up, the
   * card of the load — its measures, its keys, when it was loaded — once the rows are in.
   */
  private readSetup(view: SbpCheckView): void {
    const loaded = view.status === 'loaded';
    if (!loaded && (view.blocked || !this.canEdit())) return;
    const call: Observable<SbpMeasures> = loaded
      ? this.api.card(view.loadId).pipe(
          tap((card) => this.card.set(card)),
          map(measuresOf),
        )
      : this.api.columns(view.loadId).pipe(map(measuresOf));
    // The step waits for this answer too: a change made meanwhile would cross it and lose the revision of the load.
    this.busy.set(true);
    call.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (measures) => {
        this.busy.set(false);
        this.measures.set(measures);
      },
      error: (problem: ProblemDetail) => {
        this.busy.set(false);
        this.errors.set(problemLines(problem));
      },
    });
  }

  private lang(): string {
    return this.i18n.currentLang();
  }

  /** Runs a call that answers the check; a refusal is shown in the words of the server and changes nothing. */
  private run(call: Observable<SbpCheckView>, then?: (view: SbpCheckView) => void): void {
    this.busy.set(true);
    this.errors.set([]);
    call.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (view) => {
        this.busy.set(false);
        this.view.set(view);
        this.ready.emit(canLoad(view));
        then?.(view);
      },
      error: (problem: ProblemDetail) => {
        this.busy.set(false);
        this.errors.set(problemLines(problem));
        this.redraw.update((turn) => turn + 1);
        // What is on the screen stays as it was: rows that could be loaded before the refusal still can.
        this.ready.emit(canLoad(this.view()));
        if (isStale(problem)) this.readAnew();
      },
    });
  }
}
