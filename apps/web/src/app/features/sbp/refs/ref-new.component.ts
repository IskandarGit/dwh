import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  Injector,
  computed,
  effect,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router } from '@angular/router';
import { ProblemDetail } from '@core/models/common.models';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { SMTAlertComponent } from '@shared/ui-kit/components/alert';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMTControlComponent } from '@shared/ui-kit/components/forms/control';
import { SMTInputComponent } from '@shared/ui-kit/components/forms/input';
import { SMTDialogComponent, SMTDialogContentDirective } from '@shared/ui-kit/components/modal';
import { SMTProgressStep, SMTProgressStepperComponent } from '@shared/ui-kit/components/progress-stepper';
import { UiFormActionsComponent } from '@shared/ui/ui-form-actions.component';
import { SbpRef, SbpRefsApiService } from '../sbp-refs.api';
import { SbpRefsStore } from '../sbp-refs.store';
import { showStep } from '../sbp-steps';
import { SbpRefImportComponent } from './ref-import.component';
import {
  SbpStructureDraft,
  emptyStructureDraft,
  problemLines,
  structureDraftOf,
  structureRequest,
} from './sbp-ref-draft';
import { SbpLinkTarget, SbpStructureEditorComponent } from './structure-editor.component';

type Step = 1 | 2 | 3;

const STEPS: readonly Step[] = [1, 2, 3];

/**
 * The "new reference book" window: name, columns, rows. The book is saved when the person leaves the columns
 * step; going back to it changes the saved book. The rows step leads to the page of the book.
 */
@Component({
  selector: 'app-sbp-ref-new',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    TranslatePipe,
    SMTAlertComponent,
    SMTButtonComponent,
    SMTControlComponent,
    SMTInputComponent,
    SMTDialogComponent,
    SMTDialogContentDirective,
    SMTProgressStepperComponent,
    UiFormActionsComponent,
    SbpStructureEditorComponent,
    SbpRefImportComponent,
  ],
  templateUrl: './ref-new.component.html',
  styleUrl: '../sbp.css',
})
export class SbpRefNewComponent {
  private readonly api = inject(SbpRefsApiService);
  private readonly store = inject(SbpRefsStore);
  private readonly i18n = inject(I18nService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);

  protected readonly step = signal<Step>(1);
  protected readonly draft = signal<SbpStructureDraft>(emptyStructureDraft());
  protected readonly errors = signal<string[]>([]);
  protected readonly saving = signal(false);
  /** The book once the columns step has saved it. */
  protected readonly saved = signal<SbpRef | null>(null);

  /** The step the bar shows; it follows the step of the window. */
  protected readonly shownStep = signal('1');

  protected readonly targets = computed<SbpLinkTarget[]>(() =>
    this.store
      .refs()
      .filter((item) => item.id !== this.saved()?.id)
      .map((item) => ({ id: item.id, name: item.name })),
  );

  /** The steps as the step bar of the kit shows them: the ones behind are marked done. */
  protected readonly stepItems = computed<SMTProgressStep[]>(() => {
    this.i18n.currentLang();
    return STEPS.map((item) => ({
      id: String(item),
      label: this.i18n.translate(`sbp.new.step_${item}`),
      status: item < this.step() ? ('complete' as const) : undefined,
    }));
  });

  constructor() {
    this.store.ensureLoaded();
    effect(() => this.shownStep.set(String(this.step())));
  }

  /** A click on the step bar: the step opens when it may, otherwise the bar returns to the current one. */
  protected pickStep(id: string): void {
    this.open(Number(id) as Step);
    showStep(this.shownStep, id, () => String(this.step()), this.injector);
  }

  protected setText(field: 'name' | 'descr', event: Event): void {
    const value = (event.target as HTMLInputElement).value;
    this.draft.update((draft) => ({ ...draft, [field]: value }));
  }

  protected next(): void {
    if (this.step() === 1) {
      if (!this.draft().name.trim()) {
        this.errors.set([this.i18n.translate('error.sbp.ref_name_required')]);
        return;
      }
      this.errors.set([]);
      this.step.set(2);
      return;
    }
    if (this.step() === 2) {
      this.save(() => this.step.set(3));
      return;
    }
    this.close();
  }

  protected back(): void {
    this.errors.set([]);
    this.step.update((step) => (step > 1 ? ((step - 1) as Step) : step));
  }

  /** A step of the bar is open when it is behind, or when the book is saved already. */
  protected canOpen(step: Step): boolean {
    return step < this.step() || step === 2 || (step === 3 && !!this.saved());
  }

  protected open(step: Step): void {
    if (step === this.step() || !this.canOpen(step)) return;
    if (step === 2 && this.step() === 1 && !this.draft().name.trim()) {
      this.next();
      return;
    }
    this.errors.set([]);
    this.step.set(step);
  }

  /** A sheet was loaded: the saved book now has rows and maybe new columns. */
  protected onLoaded(ref: SbpRef): void {
    this.saved.set(ref);
    this.draft.set(structureDraftOf(ref));
    this.store.reload();
  }

  /** "Add a row": the page of the book opens with an empty row ready to fill. */
  protected addRow(): void {
    const book = this.saved();
    if (book) void this.router.navigate(['/sbp/refs', book.id], { queryParams: { addRow: 1 } });
  }

  protected close(): void {
    const book = this.saved();
    void this.router.navigate(book ? ['/sbp/refs', book.id] : ['/sbp/refs']);
  }

  private save(then: () => void): void {
    if (this.saving()) return;
    this.saving.set(true);
    const book = this.saved();
    const call = book
      ? this.api.update(book.id, structureRequest(this.draft(), book.lockVersion))
      : this.api.create(structureRequest(this.draft()));
    call.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (ref) => {
        this.saving.set(false);
        this.saved.set(ref);
        this.draft.set(structureDraftOf(ref));
        this.errors.set([]);
        this.store.reload();
        then();
      },
      error: (problem: ProblemDetail) => {
        this.saving.set(false);
        this.errors.set(problemLines(problem));
      },
    });
  }
}
