import { ChangeDetectionStrategy, Component, computed, inject, input, model } from '@angular/core';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMTCheckboxComponent } from '@shared/ui-kit/components/forms/checkbox';
import { SMTInputComponent } from '@shared/ui-kit/components/forms/input';
import { SMTSelectComponent, SMTSelectOption } from '@shared/ui-kit/components/forms/select';
import { SMTTagComponent } from '@shared/ui-kit/components/tag';
import { SBP_COL_TYPES, SbpColType } from '../sbp-refs.api';
import {
  SbpColumnDraft,
  SbpPartChoice,
  SbpStructureDraft,
  newColumnDraft,
  partChoices,
  withoutLostParts,
} from './sbp-ref-draft';

/** A book another column may point at. */
export interface SbpLinkTarget {
  id: number;
  name: string;
}

/**
 * The columns of a reference book while a person edits them: the built-in code and name with their lengths, the own
 * columns with a kind each, "hide" instead of delete. A composite column shows the parts it is built of, in order,
 * and a select that adds the next one. Used by the settings window of a book and by the "new book" steps; nothing
 * is saved here — the owner sends the draft to the server, which checks it.
 */
@Component({
  selector: 'app-sbp-structure-editor',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    TranslatePipe,
    SMTButtonComponent,
    SMTCheckboxComponent,
    SMTInputComponent,
    SMTSelectComponent,
    SMTTagComponent,
  ],
  templateUrl: './structure-editor.component.html',
  styleUrl: '../sbp.css',
})
export class SbpStructureEditorComponent {
  private readonly i18n = inject(I18nService);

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

  /** The kinds a column may have: the plain ones, then a link to each book. */
  protected readonly typeOptions = computed<SMTSelectOption<string>[]>(() => {
    this.i18n.currentLang();
    return [
      ...SBP_COL_TYPES.filter((type) => type !== 'ref').map((type) => ({
        id: type as string,
        label: this.i18n.translate(`sbp.type.${type}`),
      })),
      ...this.targets().map((target) => ({
        id: 'ref:' + target.id,
        label: this.i18n.translate('sbp.type.ref_to', { name: target.name }),
      })),
    ];
  });

  /** What a composite column may be built of: the code, the name and the other columns that hold a text. */
  private readonly parts = computed<SbpPartChoice[]>(() => {
    this.i18n.currentLang();
    return partChoices(this.draft(), {
      code: this.i18n.translate('sbp.struct.code'),
      name: this.i18n.translate('sbp.struct.name'),
    });
  });

  /** The parts a composite column is built of, in its order, by the names they go by now. */
  protected partsOf(column: SbpColumnDraft): SbpPartChoice[] {
    const known = new Map(this.parts().map((part) => [part.key, part.label]));
    return column.parts.filter((key) => known.has(key)).map((key) => ({ key, label: known.get(key) ?? '' }));
  }

  /** The parts that may still be added to a composite column: not itself and not one it has already. */
  protected partOptions(column: SbpColumnDraft): SMTSelectOption<string>[] {
    return this.parts()
      .filter((part) => part.key !== column.key && !column.parts.includes(part.key))
      .map((part) => ({ id: part.key, label: part.label }));
  }

  protected addPart(index: number, key: string | null): void {
    const column = this.draft().columns[index];
    if (key && !column.parts.includes(key)) this.setColumn(index, { parts: [...column.parts, key] });
  }

  protected removePart(index: number, key: string): void {
    this.setColumn(index, { parts: this.draft().columns[index].parts.filter((part) => part !== key) });
  }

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
      required: type === 'composite' ? false : column.required,
      parts: type === 'composite' ? column.parts : [],
    });
    // A column that became a tick or a composite one is no part of another composite column any more.
    this.draft.update(withoutLostParts);
  }

  protected addColumn(): void {
    this.draft.update((draft) => ({ ...draft, columns: [...draft.columns, newColumnDraft(draft.columns)] }));
  }

  /**
   * Hides a saved column; a column that was never saved is simply dropped from the draft. A composite column built
   * of it loses this part.
   */
  protected hide(index: number): void {
    if (this.draft().columns[index].id === null) {
      this.draft.update((draft) =>
        withoutLostParts({ ...draft, columns: draft.columns.filter((_, i) => i !== index) }),
      );
      return;
    }
    this.setColumn(index, { hidden: true });
    this.draft.update(withoutLostParts);
  }

  /** Shows a hidden column again; a composite column comes back without the parts that were hidden meanwhile. */
  protected unhide(index: number): void {
    this.setColumn(index, { hidden: false });
    this.draft.update(withoutLostParts);
  }

  protected text(event: Event): string {
    return (event.target as HTMLInputElement).value;
  }
}
