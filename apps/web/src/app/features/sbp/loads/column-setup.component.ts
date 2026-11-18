import { ChangeDetectionStrategy, Component, Signal, WritableSignal, computed, inject } from '@angular/core';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { SMTAlertComponent } from '@shared/ui-kit/components/alert';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMT_DRAWER_DATA, SMT_DRAWER_REF } from '@shared/ui-kit/components/drawer';
import { SMTCheckboxComponent } from '@shared/ui-kit/components/forms/checkbox';
import { SMTControlComponent } from '@shared/ui-kit/components/forms/control';
import { SMTInputComponent } from '@shared/ui-kit/components/forms/input';
import { SMTSelectComponent, SMTSelectOption } from '@shared/ui-kit/components/forms/select';
import { SMTTagComponent } from '@shared/ui-kit/components/tag';
import { SbpBookOption, SbpColumnChange, SbpColumnsView, SbpLoadColumn } from '../sbp-loads.api';
import {
  SBP_PLAIN_ROLES,
  SBP_SKIP,
  SBP_UNITS,
  backupChoices,
  bookOf,
  choiceChange,
  choiceOf,
  exampleText,
  inConflict,
  isLink,
  lettersText,
  ratioText,
  targetOf,
  withBookRole,
} from './sbp-columns';

/** The start of the choice "by a kind of code" in the select "how to look for": the key of the kind follows. */
const KIND = 'kind:';

/**
 * What the side panel of a column is opened with. The step of the columns owns the columns and sends every change
 * to the server; the panel reads them as they stand and says which column it shows.
 */
export interface SbpColumnSetupData {
  view: Signal<SbpColumnsView | null>;
  /** The columns of the table as it is shown: "previous" and "next" walk them. */
  shown: Signal<SbpLoadColumn[]>;
  /** The letters of the column the panel shows. */
  letters: WritableSignal<string>;
  busy: Signal<boolean>;
  errors: Signal<string[]>;
  /** Moves on with every refused change: the fields are drawn anew and show what the load holds. */
  redraw: Signal<number>;
  change: (changes: SbpColumnChange[]) => void;
}

/**
 * "Set up the column", a side panel of the step "what every column holds": every setting of one column, a field
 * per line — its name in reports, what it is, the role and the way a link is looked for, what to do with an empty
 * cell, the unit of a number. The line of the column in the table stays one line of text.
 */
@Component({
  selector: 'app-sbp-column-setup',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    TranslatePipe,
    SMTAlertComponent,
    SMTButtonComponent,
    SMTCheckboxComponent,
    SMTControlComponent,
    SMTInputComponent,
    SMTSelectComponent,
    SMTTagComponent,
  ],
  templateUrl: './column-setup.component.html',
  styleUrl: '../sbp.css',
})
export class SbpColumnSetupComponent {
  protected readonly data = inject<SbpColumnSetupData>(SMT_DRAWER_DATA);
  private readonly drawerRef = inject(SMT_DRAWER_REF);
  private readonly i18n = inject(I18nService);

  protected readonly column = computed<SbpLoadColumn | null>(() => {
    const letters = this.data.letters();
    return this.data.view()?.columns.find((column) => column.letters === letters) ?? null;
  });
  /** The fields are drawn anew for another column and after a refused change. */
  protected readonly turn = computed(() => `${this.data.letters()}:${this.data.redraw()}`);
  protected readonly link = computed(() => {
    const column = this.column();
    return !!column && isLink(column);
  });
  protected readonly book = computed<SbpBookOption | null>(() => {
    const view = this.data.view();
    const column = this.column();
    return view && column ? bookOf(view, column) : null;
  });
  protected readonly conflict = computed(() => {
    const view = this.data.view();
    const column = this.column();
    return !!view && !!column && inConflict(view, column);
  });
  protected readonly emptyCells = computed(() => this.data.view()?.empty[this.data.letters()] ?? 0);
  protected readonly roleId = computed(() => targetOf(this.column()?.role ?? '')?.roleId ?? 0);
  protected readonly choice = computed(() => {
    const column = this.column();
    return column ? choiceOf(column) : '';
  });
  protected readonly hasPrev = computed(() => this.at() > 0);
  protected readonly hasNext = computed(() => this.at() >= 0 && this.at() < this.list().length - 1);

  /** Under the name: that the header gave none, or the name the file gives when a person changed it. */
  protected readonly nameHint = computed(() => {
    const column = this.column();
    if (!column) return '';
    if (column.junk) {
      return column.junk.args['few']
        ? this.i18n.translate('sbp.cols.note.no_name_few', column.junk.args)
        : this.i18n.translate('sbp.cols.note.no_name');
    }
    return column.name !== column.fileName
      ? this.i18n.translate('sbp.cols.setup.in_file', { name: column.fileName })
      : '';
  });

  /** Under "what it is": why the program says so. */
  protected readonly whatHint = computed(() => {
    const column = this.column();
    if (!column) return '';
    const formula = column.formula;
    if (column.hidden) {
      return formula?.kind === 'sum'
        ? this.i18n.translate('sbp.cols.setup.hidden_sum', { cols: lettersText(formula.cols ?? []).text })
        : '';
    }
    if (column.role === 'calc' && formula) {
      return this.i18n.translate('sbp.cols.note.formula_fit', { ok: formula.ok, rows: formula.rows });
    }
    if (column.role !== 'text') return '';
    const lines: string[] = [];
    const note = column.note;
    if (note) {
      const key = note.code === 'key_exists' && note.args['keyBook'] ? 'key_exists_via' : note.code;
      lines.push(this.i18n.translate(`sbp.cols.note.${key}`, note.args));
    }
    if (column.formulaSheets.length) {
      lines.push(this.i18n.translate('sbp.cols.note.formula_sheets', { sheets: column.formulaSheets.join(', ') }));
    }
    return lines.join(' ');
  });

  /** Under "how to look for": the values were found in a book beside the one the header names. */
  protected readonly byHint = computed(() => {
    const sibling = this.column()?.sibling;
    if (!sibling) return '';
    const all = sibling.args['found'] === sibling.args['total'];
    return this.i18n.translate(all ? 'sbp.cols.note.sibling_all' : 'sbp.cols.note.sibling_some', sibling.args);
  });

  /** Under "when a cell is empty": how many cells are empty and what becomes of their rows. */
  protected readonly emptyHint = computed(() => {
    const column = this.column();
    const view = this.data.view();
    if (!column || !view) return '';
    const count =
      view.cut > 0
        ? this.i18n.translate('sbp.cols.empty.count_cut', { n: this.emptyCells(), cut: view.cut })
        : this.i18n.translate('sbp.cols.empty.count', { n: this.emptyCells() });
    if (column.fb) return count;
    const outcome = column.req !== false ? 'sbp.cols.empty.not_loaded' : 'sbp.cols.empty.loaded_empty';
    return `${count} — ${this.i18n.translate(outcome)}`;
  });

  /** "What it is": a link to a book, a plain kind, what the file works out, or "not loaded". */
  protected readonly whatOptions = computed<SMTSelectOption<string>[]>(() => {
    this.i18n.currentLang();
    const column = this.column();
    const options: SMTSelectOption<string>[] = [
      ...(this.data.view()?.books ?? []).map((book) => ({
        id: 'ref:' + book.id,
        label: this.i18n.translate('sbp.cols.role.book', { name: book.name }),
      })),
      ...SBP_PLAIN_ROLES.map((role) => ({ id: role as string, label: this.i18n.translate(`sbp.cols.role.${role}`) })),
    ];
    if (column?.formula) options.push(this.calcOption(column));
    return [...options, { id: SBP_SKIP, label: this.i18n.translate('sbp.cols.role.skip') }];
  });

  /** The roles of the book of the link; 0 — the main role. */
  protected readonly roleOptions = computed<SMTSelectOption<number>[]>(() => {
    const book = this.book();
    if (!book) return [];
    const none = this.i18n.translate('sbp.cols.book_role_none');
    return [{ id: 0, label: book.mainRole || none }, ...book.roles.map((role) => ({ id: role.id, label: role.name }))];
  });

  /** How the values of the link are looked for: by its own code, by each other kind of code, by name. */
  protected readonly byOptions = computed<SMTSelectOption<string>[]>(() => {
    this.i18n.currentLang();
    const kinds = this.book()?.kinds ?? [];
    if (!kinds.length) {
      return [
        { id: 'code', label: this.i18n.translate('sbp.cols.by.code') },
        { id: 'name', label: this.i18n.translate('sbp.cols.by.name') },
      ];
    }
    return [
      { id: 'code', label: this.i18n.translate('sbp.cols.by.code_own') },
      ...kinds.map((kind) => ({
        id: KIND + kind.key,
        label: this.i18n.translate('sbp.cols.by.kind', { name: kind.name }),
      })),
      { id: 'name', label: this.i18n.translate('sbp.cols.by.name') },
    ];
  });

  protected readonly byChoice = computed(() => {
    const column = this.column();
    if (column?.by === 'name') return 'name';
    return column?.kind ? KIND + column.kind : 'code';
  });

  /** The columns an empty cell of the link may be taken from. */
  protected readonly backupOptions = computed<SMTSelectOption<string>[]>(() => {
    const view = this.data.view();
    const column = this.column();
    if (!view || !column) return [];
    return backupChoices(view, column).map((other) => ({
      id: other.letters,
      label: this.i18n.translate('sbp.cols.empty.from', { col: other.letters, name: other.name }),
    }));
  });

  protected readonly unitOptions = computed<SMTSelectOption<number>[]>(() => {
    this.i18n.currentLang();
    return SBP_UNITS.map((unit) => ({ id: unit as number, label: this.i18n.translate(unitKey(unit)) }));
  });

  /**
   * The columns "previous" and "next" walk: the shown ones; when the column of the panel is not among them (it is
   * not loaded now, and such are folded away) — all the columns, so the panel is not a dead end.
   */
  private readonly list = computed(() => {
    const shown = this.data.shown();
    const letters = this.data.letters();
    return shown.some((column) => column.letters === letters) ? shown : (this.data.view()?.columns ?? []);
  });
  private readonly at = computed(() => this.list().findIndex((column) => column.letters === this.data.letters()));

  protected onName(column: SbpLoadColumn, event: Event): void {
    const name = (event.target as HTMLInputElement).value;
    if (name.trim() !== column.name) this.data.change([{ letters: column.letters, name }]);
  }

  protected onChoice(column: SbpLoadColumn, choice: string | null): void {
    if (choice && choice !== choiceOf(column)) this.data.change([choiceChange(column.letters, choice)]);
  }

  protected onBookRole(column: SbpLoadColumn, roleId: number | null): void {
    if (roleId === null || roleId === this.roleId()) return;
    this.data.change([{ letters: column.letters, role: withBookRole(column, roleId ? String(roleId) : '') }]);
  }

  protected onBy(column: SbpLoadColumn, choice: string | null): void {
    if (!choice || choice === this.byChoice()) return;
    if (choice.startsWith(KIND)) {
      this.data.change([{ letters: column.letters, kind: choice.slice(KIND.length) }]);
    } else if (choice === 'name') {
      this.data.change([{ letters: column.letters, by: 'name' }]);
    } else {
      this.data.change([{ letters: column.letters, by: 'code', kind: '' }]);
    }
  }

  protected onReq(column: SbpLoadColumn, req: boolean): void {
    this.data.change([{ letters: column.letters, req }]);
  }

  protected onBackup(column: SbpLoadColumn, letters: string | null): void {
    if ((letters ?? '') !== column.fb) this.data.change([{ letters: column.letters, fb: letters ?? '' }]);
  }

  protected onUnit(column: SbpLoadColumn, unit: number | null): void {
    if (unit !== null && unit !== column.unit) this.data.change([{ letters: column.letters, unit }]);
  }

  /** A value of the file as a person reads it: a long fraction is rounded. */
  protected shown(example: string): string {
    return exampleText(example, this.i18n.currentLang());
  }

  /** Shows the column before or after the shown one, in the order of the table. */
  protected step(by: -1 | 1): void {
    const next = this.list()[this.at() + by];
    if (this.at() >= 0 && next) this.data.letters.set(next.letters);
  }

  protected done(): void {
    this.drawerRef.close();
  }

  /** The choice "the file works it out": a sum of columns or a ratio of two. */
  private calcOption(column: SbpLoadColumn): SMTSelectOption<string> {
    const formula = column.formula;
    const label =
      formula?.kind === 'sum'
        ? this.i18n.translate('sbp.cols.role.calc_sum', { cols: lettersText(formula.cols ?? []).text })
        : this.i18n.translate('sbp.cols.role.calc_ratio', { formula: formula ? ratioText(formula) : '' });
    return { id: 'calc', label };
  }
}

function unitKey(unit: number): string {
  if (unit === 1000) return 'sbp.cols.unit.thousands';
  return unit === 1000000 ? 'sbp.cols.unit.millions' : 'sbp.cols.unit.as_is';
}
