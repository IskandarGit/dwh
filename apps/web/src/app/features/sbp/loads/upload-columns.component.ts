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
import { Observable } from 'rxjs';
import { ProblemDetail } from '@core/models/common.models';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { SMTAlertComponent } from '@shared/ui-kit/components/alert';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMTCheckboxComponent } from '@shared/ui-kit/components/forms/checkbox';
import { SMTInputComponent } from '@shared/ui-kit/components/forms/input';
import { SMTSelectComponent, SMTSelectOption } from '@shared/ui-kit/components/forms/select';
import { SMTTagComponent } from '@shared/ui-kit/components/tag';
import { isStale, problemLines } from '../refs/sbp-ref-draft';
import { SbpBookOption, SbpColumnChange, SbpColumnsView, SbpLoadColumn, SbpLoadsApiService } from '../sbp-loads.api';
import {
  SBP_PLAIN_ROLES,
  SBP_SKIP,
  SBP_UNITS,
  applyToMarked,
  backupChoices,
  bookOf,
  choiceChange,
  choiceOf,
  columnsReady,
  countColumns,
  hideOthers,
  isLink,
  lettersText,
  ratioText,
  targetOf,
  withBookRole,
} from './sbp-columns';
import { SbpMeasurePick, SbpMeasuresComponent } from './measures.component';
import { measuresMatter } from './sbp-measures';

/** The start of the choice "by a kind of code" in the select "how to look for": the key of the kind follows. */
const KIND = 'kind:';

/**
 * The step "what every column holds" of the wizard that loads a data file. The program says of every column what
 * it is — a link to a reference book, a number, a date, a number of a document, a text, a value the file works out
 * itself — and a person corrects it. Every change goes to the server at once, and the server answers with the
 * columns as they stand: a link that turned to another book comes back with its settings found anew.
 */
@Component({
  selector: 'app-sbp-upload-columns',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    TranslatePipe,
    SMTAlertComponent,
    SMTButtonComponent,
    SMTCheckboxComponent,
    SMTInputComponent,
    SMTSelectComponent,
    SMTTagComponent,
    SbpMeasuresComponent,
  ],
  templateUrl: './upload-columns.component.html',
  styleUrl: '../sbp.css',
})
export class SbpUploadColumnsComponent {
  private readonly api = inject(SbpLoadsApiService);
  private readonly i18n = inject(I18nService);
  private readonly destroyRef = inject(DestroyRef);

  readonly loadId = input.required<number>();
  /** Whether a person may go on from the step. */
  readonly ready = output<boolean>();

  protected readonly view = signal<SbpColumnsView | null>(null);
  protected readonly busy = signal(false);
  protected readonly errors = signal<string[]>([]);
  /** Moves on with every refused change: the rows are drawn anew, so a field shows what the load holds. */
  protected readonly redraw = signal(0);
  /** The letters of the columns marked with their checkboxes. */
  protected readonly marked = signal<ReadonlySet<string>>(new Set());
  /** The columns that are not loaded are folded away. */
  protected readonly foldSkipped = signal(false);
  /** The choice of "what it is" for all the marked columns. */
  protected readonly bulkChoice = signal('');

  protected readonly counts = computed(() => countColumns(this.view()?.columns ?? []));
  protected readonly shown = computed(() => {
    const columns = this.view()?.columns ?? [];
    return this.foldSkipped() ? columns.filter((column) => !column.hidden) : columns;
  });
  protected readonly allMarked = computed(() => {
    const shown = this.shown();
    return shown.length > 0 && shown.every((column) => this.marked().has(column.letters));
  });
  /** The measures are shown when a person has something to choose or to know of them. */
  protected readonly measuresShown = computed(() => {
    const view = this.view();
    return !!view && measuresMatter(view.measures, view.measureOptions);
  });
  protected readonly markedLetters = computed(() =>
    (this.view()?.columns ?? [])
      .filter((column) => this.marked().has(column.letters))
      .map((column) => column.letters)
      .join(', '),
  );

  /** "What it is" for a column the file does not work out: a link to a book, a plain kind, or "not loaded". */
  protected readonly plainOptions = computed<SMTSelectOption<string>[]>(() => {
    this.i18n.currentLang();
    return [
      ...(this.view()?.books ?? []).map((book) => ({
        id: 'ref:' + book.id,
        label: this.i18n.translate('sbp.cols.role.book', { name: book.name }),
      })),
      ...SBP_PLAIN_ROLES.map((role) => ({ id: role as string, label: this.i18n.translate(`sbp.cols.role.${role}`) })),
      { id: SBP_SKIP, label: this.i18n.translate('sbp.cols.role.skip') },
    ];
  });

  /** "What it is" of the columns the file works out, by their letters: the formula stands before "not loaded". */
  protected readonly whatOptions = computed<Record<string, SMTSelectOption<string>[]>>(() => {
    const plain = this.plainOptions();
    const options: Record<string, SMTSelectOption<string>[]> = {};
    for (const column of this.view()?.columns ?? []) {
      if (column.formula)
        options[column.letters] = [...plain.slice(0, -1), this.calcOption(column), ...plain.slice(-1)];
    }
    return options;
  });

  protected readonly unitOptions = computed<SMTSelectOption<number>[]>(() => {
    this.i18n.currentLang();
    return SBP_UNITS.map((unit) => ({ id: unit as number, label: this.i18n.translate(unitKey(unit)) }));
  });

  protected readonly byOptions = computed<SMTSelectOption<string>[]>(() => {
    this.i18n.currentLang();
    return [
      { id: 'code', label: this.i18n.translate('sbp.cols.by.code') },
      { id: 'name', label: this.i18n.translate('sbp.cols.by.name') },
    ];
  });

  /**
   * How the values of a link are looked for when its book has other kinds of code, by the id of the book: by its
   * own code, by each other kind of code, by name.
   */
  protected readonly kindByOptions = computed<Record<number, SMTSelectOption<string>[]>>(() => {
    this.i18n.currentLang();
    return Object.fromEntries(
      (this.view()?.books ?? [])
        .filter((book) => book.kinds.length > 0)
        .map((book) => [
          book.id,
          [
            { id: 'code', label: this.i18n.translate('sbp.cols.by.code_own') },
            ...book.kinds.map((kind) => ({
              id: KIND + kind.key,
              label: this.i18n.translate('sbp.cols.by.kind', { name: kind.name }),
            })),
            { id: 'name', label: this.i18n.translate('sbp.cols.by.name') },
          ],
        ]),
    );
  });

  /** The roles of every book that has them switched on, by the id of the book; 0 — the main role. */
  protected readonly roleOptions = computed<Record<number, SMTSelectOption<number>[]>>(() => {
    const none = this.i18n.translate('sbp.cols.book_role_none');
    return Object.fromEntries(
      (this.view()?.books ?? []).map((book) => [
        book.id,
        [{ id: 0, label: book.mainRole || none }, ...book.roles.map((role) => ({ id: role.id, label: role.name }))],
      ]),
    );
  });

  /** The columns an empty cell of a link may be taken from, by the letters of the link. */
  protected readonly backupOptions = computed<Record<string, SMTSelectOption<string>[]>>(() => {
    const view = this.view();
    if (!view) return {};
    return Object.fromEntries(
      view.columns.filter(isLink).map((column) => [
        column.letters,
        backupChoices(view, column).map((other) => ({
          id: other.letters,
          label: this.i18n.translate('sbp.cols.empty.from', { col: other.letters, name: other.name }),
        })),
      ]),
    );
  });

  protected readonly cutOptions = computed<SMTSelectOption<number>[]>(() =>
    (this.view()?.cuts ?? []).map((part, index) => ({
      id: index + 1,
      label:
        part.firstRow > 0
          ? this.i18n.translate('sbp.cols.cut', {
              n: index + 1,
              from: part.firstRow,
              to: part.lastRow,
              title: part.title.join(', '),
            })
          : this.i18n.translate('sbp.cols.cut_empty', { n: index + 1 }),
    })),
  );

  constructor() {
    effect(() => {
      const id = this.loadId();
      untracked(() => {
        this.marked.set(new Set());
        this.run(this.api.columns(id));
      });
    });
  }

  protected choice(column: SbpLoadColumn): string {
    return choiceOf(column);
  }

  protected link(column: SbpLoadColumn): boolean {
    return isLink(column);
  }

  protected book(column: SbpLoadColumn): SbpBookOption | null {
    const view = this.view();
    return view ? bookOf(view, column) : null;
  }

  protected roleId(column: SbpLoadColumn): number {
    return targetOf(column.role)?.roleId ?? 0;
  }

  protected emptyCells(column: SbpLoadColumn): number {
    return this.view()?.empty[column.letters] ?? 0;
  }

  protected bookNames(ids: number[]): string {
    const books = this.view()?.books ?? [];
    return ids
      .map((id) => books.find((book) => book.id === id)?.name ?? '')
      .filter((name) => name !== '')
      .map((name) => `«${name}»`)
      .join(' / ');
  }

  protected onChoice(column: SbpLoadColumn, choice: string | null): void {
    if (choice && choice !== choiceOf(column)) this.change([choiceChange(column.letters, choice)]);
  }

  protected onName(column: SbpLoadColumn, event: Event): void {
    const name = (event.target as HTMLInputElement).value;
    if (name.trim() !== column.name) this.change([{ letters: column.letters, name }]);
  }

  protected onBookRole(column: SbpLoadColumn, roleId: number | null): void {
    if (roleId === null || roleId === this.roleId(column)) return;
    this.change([{ letters: column.letters, role: withBookRole(column, roleId ? String(roleId) : '') }]);
  }

  /** The choice of "how to look for" a link stands at: by name, by a kind of code, or by the own code. */
  protected byChoice(column: SbpLoadColumn): string {
    if (column.by === 'name') return 'name';
    return column.kind ? KIND + column.kind : 'code';
  }

  protected onBy(column: SbpLoadColumn, choice: string | null): void {
    if (!choice || choice === this.byChoice(column)) return;
    if (choice.startsWith(KIND)) {
      this.change([{ letters: column.letters, kind: choice.slice(KIND.length) }]);
    } else if (choice === 'name') {
      this.change([{ letters: column.letters, by: 'name' }]);
    } else {
      this.change([{ letters: column.letters, by: 'code', kind: '' }]);
    }
  }

  protected onReq(column: SbpLoadColumn, req: boolean): void {
    this.change([{ letters: column.letters, req }]);
  }

  protected onBackup(column: SbpLoadColumn, letters: string | null): void {
    if ((letters ?? '') !== column.fb) this.change([{ letters: column.letters, fb: letters ?? '' }]);
  }

  protected onUnit(column: SbpLoadColumn, unit: number | null): void {
    if (unit !== null && unit !== column.unit) this.change([{ letters: column.letters, unit }]);
  }

  protected onMeasure(pick: SbpMeasurePick): void {
    this.change([{ letters: pick.letters, measure: pick.measure }]);
  }

  protected onCut(part: number | null): void {
    if (part !== null && part !== this.view()?.cut) this.change([], part);
  }

  protected toggleMark(column: SbpLoadColumn, on: boolean): void {
    const next = new Set(this.marked());
    if (on) next.add(column.letters);
    else next.delete(column.letters);
    this.marked.set(next);
  }

  protected toggleAll(on: boolean): void {
    this.marked.set(on ? new Set(this.shown().map((column) => column.letters)) : new Set());
  }

  protected applyBulk(): void {
    const view = this.view();
    if (!view || !this.bulkChoice()) return;
    this.change(applyToMarked(view.columns, this.marked(), this.bulkChoice()));
  }

  protected skipOthers(): void {
    const view = this.view();
    if (view) this.change(hideOthers(view.columns, this.marked()));
  }

  protected clearMarks(): void {
    this.marked.set(new Set());
  }

  protected toggleFold(): void {
    this.foldSkipped.update((folded) => !folded);
  }

  protected reset(): void {
    if (!this.busy()) this.run(this.api.resetColumns(this.loadId()));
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

  private change(columns: SbpColumnChange[], cut?: number): void {
    if (this.busy() || (columns.length === 0 && cut === undefined)) return;
    this.run(this.api.changeColumns(this.loadId(), columns, cut));
  }

  /** A refusal is shown in the words of the server and changes nothing on the screen. */
  private run(call: Observable<SbpColumnsView>): void {
    this.busy.set(true);
    this.errors.set([]);
    call.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (view) => {
        this.busy.set(false);
        this.view.set(view);
        this.ready.emit(columnsReady(view));
      },
      error: (problem: ProblemDetail) => {
        this.busy.set(false);
        this.errors.set(problemLines(problem));
        this.redraw.update((turn) => turn + 1);
        this.ready.emit(columnsReady(this.view()));
        if (isStale(problem)) this.readAnew();
      },
    });
  }

  /** The load was changed elsewhere: the columns are read anew and the refusal stays in view. */
  private readAnew(): void {
    this.api
      .columns(this.loadId())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (view) => {
          this.view.set(view);
          this.marked.set(new Set());
          this.ready.emit(columnsReady(view));
          this.errors.set([this.i18n.translate('sbp.common.stale_refreshed')]);
        },
        error: (again: ProblemDetail) => this.errors.set(problemLines(again)),
      });
  }
}

function unitKey(unit: number): string {
  if (unit === 1000) return 'sbp.cols.unit.thousands';
  return unit === 1000000 ? 'sbp.cols.unit.millions' : 'sbp.cols.unit.as_is';
}
