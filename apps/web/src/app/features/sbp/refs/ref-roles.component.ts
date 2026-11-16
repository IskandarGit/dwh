import { ChangeDetectionStrategy, Component, computed, input, model } from '@angular/core';
import { TranslatePipe } from '@core/services/i18n.service';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMTInputComponent } from '@shared/ui-kit/components/forms/input';
import { SMTSwitchComponent } from '@shared/ui-kit/components/forms/switch';
import { SMTTagComponent } from '@shared/ui-kit/components/tag';
import { SbpRolesDraft } from './sbp-ref-draft';

const NAME_MAX = 60;

/**
 * The roles of a reference book, one line in its settings: the switch "roles in reports", the main role (it may
 * have no name), the added roles and "+ role". Nothing is saved here: every change stays in the draft of the
 * window and goes to the server with its one "Save"; "Cancel" of the window drops it.
 */
@Component({
  selector: 'app-sbp-ref-roles',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [TranslatePipe, SMTButtonComponent, SMTInputComponent, SMTSwitchComponent, SMTTagComponent],
  templateUrl: './ref-roles.component.html',
  styleUrl: '../sbp.css',
})
export class SbpRefRolesComponent {
  /** The roles as they are typed in the window. */
  readonly draft = model.required<SbpRolesDraft>();
  readonly disabled = input(false);

  /** The names of the added roles, for the line shown while roles are switched off. */
  protected readonly addedNames = computed(() =>
    this.draft()
      .roles.filter((role) => !role.main && role.name.trim())
      .map((role) => `«${role.name.trim()}»`)
      .join(', '),
  );

  protected readonly nameMax = NAME_MAX;

  protected toggle(on: boolean): void {
    this.draft.update((draft) => ({ ...draft, on }));
  }

  /** A new role: an empty field at the end of the line; the server refuses a role left without a name. */
  protected add(): void {
    this.draft.update((draft) => ({ ...draft, roles: [...draft.roles, { id: null, name: '', main: false }] }));
  }

  protected setName(at: number, event: Event): void {
    const name = (event.target as HTMLInputElement).value;
    this.draft.update((draft) => ({
      ...draft,
      roles: draft.roles.map((role, i) => (i === at ? { ...role, name } : role)),
    }));
  }

  protected remove(at: number): void {
    this.draft.update((draft) => ({ ...draft, roles: draft.roles.filter((_, i) => i !== at) }));
  }
}
