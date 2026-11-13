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
import { ProblemDetail } from '@core/models/common.models';
import { TranslatePipe } from '@core/services/i18n.service';
import { SMTAlertComponent } from '@shared/ui-kit/components/alert';
import { SMTControlComponent } from '@shared/ui-kit/components/forms/control';
import { SMTInputComponent } from '@shared/ui-kit/components/forms/input';
import { SMTDialogComponent, SMTDialogContentDirective } from '@shared/ui-kit/components/modal';
import { UiFormActionsComponent } from '@shared/ui/ui-form-actions.component';
import { SbpRef, SbpRefsApiService } from '../sbp-refs.api';
import { SbpRefsStore } from '../sbp-refs.store';
import { SbpRefRolesComponent } from './ref-roles.component';
import {
  SbpStructureDraft,
  emptyStructureDraft,
  problemLines,
  structureDraftOf,
  structureRequest,
} from './sbp-ref-draft';
import { SbpLinkTarget, SbpStructureEditorComponent } from './structure-editor.component';

/**
 * The "Settings" window of a reference book: its name and description, its roles and its columns. The roles are
 * saved at once; the rest is saved with "Save". A person who may not change the book sees it all and may only close.
 */
@Component({
  selector: 'app-sbp-ref-setup',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    TranslatePipe,
    SMTAlertComponent,
    SMTControlComponent,
    SMTInputComponent,
    SMTDialogComponent,
    SMTDialogContentDirective,
    UiFormActionsComponent,
    SbpRefRolesComponent,
    SbpStructureEditorComponent,
  ],
  templateUrl: './ref-setup.component.html',
  styleUrl: '../sbp.css',
})
export class SbpRefSetupComponent {
  private readonly api = inject(SbpRefsApiService);
  private readonly store = inject(SbpRefsStore);
  private readonly destroyRef = inject(DestroyRef);

  readonly ref = input.required<SbpRef>();
  readonly open = input(false);
  readonly canEdit = input(false);
  readonly closed = output<void>();
  /** The book after its name, description or columns were saved. */
  readonly saved = output<SbpRef>();
  /** The book after a role or the switch of roles changed. */
  readonly rolesChanged = output<SbpRef>();

  protected readonly draft = signal<SbpStructureDraft>(emptyStructureDraft());
  protected readonly errors = signal<string[]>([]);
  protected readonly saving = signal(false);

  /** The books a column may point at: every live book but this one. */
  protected readonly targets = computed<SbpLinkTarget[]>(() =>
    this.store
      .refs()
      .filter((item) => item.id !== this.ref().id)
      .map((item) => ({ id: item.id, name: item.name })),
  );

  constructor() {
    // Each opening starts from the book as it is saved; a role changed meanwhile keeps the typed columns.
    effect(() => {
      if (!this.open()) return;
      untracked(() => {
        this.draft.set(structureDraftOf(this.ref()));
        this.errors.set([]);
      });
    });
  }

  protected setText(field: 'name' | 'descr', event: Event): void {
    const value = (event.target as HTMLInputElement).value;
    this.draft.update((draft) => ({ ...draft, [field]: value }));
  }

  protected save(): void {
    const ref = this.ref();
    if (this.saving()) return;
    this.saving.set(true);
    this.api
      .update(ref.id, structureRequest(this.draft(), ref.lockVersion))
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (saved) => {
          this.saving.set(false);
          this.saved.emit(saved);
        },
        error: (problem: ProblemDetail) => {
          this.saving.set(false);
          this.errors.set(problemLines(problem));
        },
      });
  }
}
