import { ChangeDetectionStrategy, Component, computed, input, model } from '@angular/core';
import { TranslatePipe } from '@core/services/i18n.service';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SBP_COL_TYPES, SbpColType } from '../sbp-refs.api';
import { SbpColumnDraft, SbpStructureDraft, newColumnDraft } from './sbp-ref-draft';

/** A book another column may point at. */
export interface SbpLinkTarget {
  id: number;
  name: string;
}

/**
 * The columns of a reference book while a person edits them: the built-in code and name with their lengths, the own
 * columns with a kind each, "hide" instead of delete. Used by the settings window of a book and by the "new book"
 * steps; nothing is saved here — the owner sends the draft to the server, which checks it.
 */
@Component({
  selector: 'app-sbp-structure-editor',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [TranslatePipe, SMTButtonComponent],
  templateUrl: './structure-editor.component.html',
  styleUrl: '../sbp.css',
})
export class SbpStructureEditorComponent {
  /** The books a column may point at: every live book but this one. */
  readonly targets = input<SbpLinkTarget[]>([]);
  readonly disabled = input(false);
  readonly draft = model.required<SbpStructureDraft>();

  protected readonly visible = computed(() =>
    this.draft()
      .columns.map((column, index) => ({ column, index }))
      .filter((entry) => !entry.column.hidden),
  );

  protected readonly hidden = computed(() =>
    this.draft()
      .columns.map((column, index) => ({ column, index }))
      .filter((entry) => entry.column.hidden),
  );

  protected readonly plainTypes = SBP_COL_TYPES.filter((type) => type !== 'ref');

  /** The value of the kind select: a plain kind, or `ref:<book id>` for a link. */
  protected typeValue(column: SbpColumnDraft): string {
    return column.type === 'ref' ? `ref:${column.targetRefId ?? ''}` : column.type;
  }

  protected setHead(patch: Partial<SbpStructureDraft>): void {
    this.draft.update((draft) => ({ ...draft, ...patch }));
  }

  protected setColumn(index: number, patch: Partial<SbpColumnDraft>): void {
    this.draft.update((draft) => ({
      ...draft,
      columns: draft.columns.map((column, i) => (i === index ? { ...column, ...patch } : column)),
    }));
  }

  protected setType(index: number, value: string): void {
    if (value.startsWith('ref:')) {
      const id = value.slice(4);
      this.setColumn(index, { type: 'ref', targetRefId: id ? Number(id) : null });
      return;
    }
    const type = value as SbpColType;
    const column = this.draft().columns[index];
    this.setColumn(index, {
      type,
      targetRefId: null,
      textLen: type === 'text' && !column.textLen ? '100' : column.textLen,
    });
  }

  protected addColumn(): void {
    this.draft.update((draft) => ({ ...draft, columns: [...draft.columns, newColumnDraft()] }));
  }

  /** Hides a saved column; a column that was never saved is simply dropped from the draft. */
  protected hide(index: number): void {
    if (this.draft().columns[index].id === null) {
      this.draft.update((draft) => ({ ...draft, columns: draft.columns.filter((_, i) => i !== index) }));
      return;
    }
    this.setColumn(index, { hidden: true });
  }

  protected unhide(index: number): void {
    this.setColumn(index, { hidden: false });
  }

  protected text(event: Event): string {
    return (event.target as HTMLInputElement | HTMLSelectElement).value;
  }

  protected checked(event: Event): boolean {
    return (event.target as HTMLInputElement).checked;
  }
}
