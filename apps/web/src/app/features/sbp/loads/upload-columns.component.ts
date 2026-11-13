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
import { TranslatePipe } from '@core/services/i18n.service';
import { SMTAlertComponent } from '@shared/ui-kit/components/alert';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { problemLines } from '../refs/sbp-ref-draft';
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

/**
 * The step "what every column holds" of the wizard that loads a data file. The program says of every column what
 * it is — a link to a reference book, a number, a date, a number of a document, a text, a value the file works out
 * itself — and a person corrects it. Every change goes to the server at once, and the server answers with the
 * columns as they stand: a link that turned to another book comes back with its settings found anew.
 */
@Component({
  selector: 'app-sbp-upload-columns',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [TranslatePipe, SMTAlertComponent, SMTButtonComponent],
  templateUrl: './upload-columns.component.html',
  styleUrl: '../sbp.css',
})
export class SbpUploadColumnsComponent {
  private readonly api = inject(SbpLoadsApiService);
  private readonly destroyRef = inject(DestroyRef);

  readonly loadId = input.required<number>();
  /** Whether a person may go on from the step. */
  readonly ready = output<boolean>();

  protected readonly view = signal<SbpColumnsView | null>(null);
  protected readonly busy = signal(false);
  protected readonly errors = signal<string[]>([]);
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
  protected readonly markedLetters = computed(() =>
    (this.view()?.columns ?? [])
      .filter((column) => this.marked().has(column.letters))
      .map((column) => column.letters)
      .join(', '),
  );

  protected readonly plainRoles = SBP_PLAIN_ROLES;
  protected readonly units = SBP_UNITS;
  protected readonly skip = SBP_SKIP;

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

  protected backups(column: SbpLoadColumn): SbpLoadColumn[] {
    const view = this.view();
    return view ? backupChoices(view, column) : [];
  }

  protected sumLetters(column: SbpLoadColumn): { text: string; count: number; short: boolean } {
    return lettersText(column.formula?.cols ?? []);
  }

  protected ratio(column: SbpLoadColumn): string {
    return column.formula ? ratioText(column.formula) : '';
  }

  protected bookNames(ids: number[]): string {
    const books = this.view()?.books ?? [];
    return ids
      .map((id) => books.find((book) => book.id === id)?.name ?? '')
      .filter((name) => name !== '')
      .map((name) => `«${name}»`)
      .join(' / ');
  }

  protected unitKey(unit: number): string {
    if (unit === 1000) return 'sbp.cols.unit.thousands';
    return unit === 1000000 ? 'sbp.cols.unit.millions' : 'sbp.cols.unit.as_is';
  }

  protected onChoice(column: SbpLoadColumn, event: Event): void {
    this.change([choiceChange(column.letters, (event.target as HTMLSelectElement).value)]);
  }

  protected onName(column: SbpLoadColumn, event: Event): void {
    const name = (event.target as HTMLInputElement).value;
    if (name.trim() !== column.name) this.change([{ letters: column.letters, name }]);
  }

  protected onBookRole(column: SbpLoadColumn, event: Event): void {
    const role = withBookRole(column, (event.target as HTMLSelectElement).value);
    this.change([{ letters: column.letters, role }]);
  }

  protected onBy(column: SbpLoadColumn, event: Event): void {
    const by = (event.target as HTMLSelectElement).value === 'name' ? 'name' : 'code';
    this.change([{ letters: column.letters, by }]);
  }

  protected onReq(column: SbpLoadColumn, event: Event): void {
    this.change([{ letters: column.letters, req: (event.target as HTMLInputElement).checked }]);
  }

  protected onBackup(column: SbpLoadColumn, event: Event): void {
    this.change([{ letters: column.letters, fb: (event.target as HTMLSelectElement).value }]);
  }

  protected onUnit(column: SbpLoadColumn, event: Event): void {
    this.change([{ letters: column.letters, unit: Number((event.target as HTMLSelectElement).value) }]);
  }

  protected onCut(event: Event): void {
    this.change([], Number((event.target as HTMLSelectElement).value));
  }

  protected toggleMark(column: SbpLoadColumn, event: Event): void {
    const next = new Set(this.marked());
    if ((event.target as HTMLInputElement).checked) next.add(column.letters);
    else next.delete(column.letters);
    this.marked.set(next);
  }

  protected toggleAll(event: Event): void {
    const on = (event.target as HTMLInputElement).checked;
    this.marked.set(on ? new Set(this.shown().map((column) => column.letters)) : new Set());
  }

  protected setBulkChoice(event: Event): void {
    this.bulkChoice.set((event.target as HTMLSelectElement).value);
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
        this.ready.emit(columnsReady(this.view()));
      },
    });
  }
}
