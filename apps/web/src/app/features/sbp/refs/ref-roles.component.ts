import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, input, output, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable } from 'rxjs';
import { ProblemDetail } from '@core/models/common.models';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { SMTAlertComponent } from '@shared/ui-kit/components/alert';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMTInputComponent } from '@shared/ui-kit/components/forms/input';
import { SMTSwitchComponent } from '@shared/ui-kit/components/forms/switch';
import { SMTTagComponent } from '@shared/ui-kit/components/tag';
import { SbpRef, SbpRefsApiService, SbpRole } from '../sbp-refs.api';
import { isStale, problemLines, staleLines } from './sbp-ref-draft';

const NAME_MAX = 60;

/** The role whose name is being typed: an existing one by id, or `new`. */
interface RoleEdit {
  roleId: number | 'new';
  name: string;
}

/**
 * The roles of a reference book, one line in its settings: the switch "roles in reports", the main role (it may
 * have no name), the added roles with "rename" and "remove", and "+ role". Every action is saved at once; the
 * server checks the name and answers with the book.
 */
@Component({
  selector: 'app-sbp-ref-roles',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    NgTemplateOutlet,
    TranslatePipe,
    SMTAlertComponent,
    SMTButtonComponent,
    SMTInputComponent,
    SMTSwitchComponent,
    SMTTagComponent,
  ],
  templateUrl: './ref-roles.component.html',
  styleUrl: '../sbp.css',
})
export class SbpRefRolesComponent {
  private readonly api = inject(SbpRefsApiService);
  private readonly i18n = inject(I18nService);
  private readonly destroyRef = inject(DestroyRef);

  readonly ref = input.required<SbpRef>();
  readonly disabled = input(false);
  /** The book after a role or the switch changed. */
  readonly changed = output<SbpRef>();

  protected readonly edit = signal<RoleEdit | null>(null);
  protected readonly errors = signal<string[]>([]);
  protected readonly saving = signal(false);

  protected readonly added = computed<SbpRole[]>(() => this.ref().roles.filter((role) => !role.main));
  /** The names of the added roles, for the line shown while roles are switched off. */
  protected readonly addedNames = computed(() =>
    this.added()
      .map((role) => `«${role.name}»`)
      .join(', '),
  );

  protected readonly nameMax = NAME_MAX;

  protected toggle(on: boolean): void {
    this.edit.set(null);
    this.send(this.api.setRolesOn(this.ref().id, on, this.ref().lockVersion));
  }

  protected startAdd(): void {
    this.errors.set([]);
    this.edit.set({ roleId: 'new', name: '' });
  }

  protected startRename(role: SbpRole): void {
    this.errors.set([]);
    this.edit.set({ roleId: role.id, name: role.name });
  }

  protected setName(event: Event): void {
    const name = (event.target as HTMLInputElement).value;
    this.edit.update((edit) => (edit ? { ...edit, name } : edit));
  }

  protected cancel(): void {
    this.edit.set(null);
    this.errors.set([]);
  }

  protected save(): void {
    const edit = this.edit();
    if (!edit) return;
    const refId = this.ref().id;
    this.send(
      edit.roleId === 'new'
        ? this.api.addRole(refId, edit.name)
        : this.api.renameRole(refId, edit.roleId, edit.name, this.ref().lockVersion),
    );
  }

  protected remove(role: SbpRole): void {
    this.edit.set(null);
    this.send(this.api.deleteRole(this.ref().id, role.id));
  }

  private send(call: Observable<SbpRef>): void {
    if (this.saving()) return;
    this.saving.set(true);
    call.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (ref) => {
        this.saving.set(false);
        this.edit.set(null);
        this.errors.set([]);
        this.changed.emit(ref);
      },
      error: (problem: ProblemDetail) => {
        this.saving.set(false);
        this.errors.set(problemLines(problem));
        if (isStale(problem)) this.readAnew(problem);
      },
    });
  }

  /** The book was changed elsewhere: it is read anew and handed to the page, and the refusal stays in view. */
  private readAnew(problem: ProblemDetail): void {
    this.api
      .get(this.ref().id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (ref) => {
          this.edit.set(null);
          this.changed.emit(ref);
          this.errors.set(staleLines(problem, this.i18n.translate('sbp.common.stale_refreshed')));
        },
        error: (again: ProblemDetail) => this.errors.set(problemLines(again)),
      });
  }
}
