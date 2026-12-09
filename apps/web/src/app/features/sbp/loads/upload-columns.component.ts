import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  Signal,
  TemplateRef,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable } from 'rxjs';
import { ProblemDetail } from '@core/models/common.models';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { SMTAlertComponent } from '@shared/ui-kit/components/alert';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMTDrawerRef, SMTDrawerService } from '@shared/ui-kit/components/drawer';
import { SMTCheckboxComponent } from '@shared/ui-kit/components/forms/checkbox';
import { SMTSelectComponent, SMTSelectOption } from '@shared/ui-kit/components/forms/select';
import { ColumnInfo, TableConfig } from '@shared/ui-kit/components/table/table.types';
import { SMTTagComponent } from '@shared/ui-kit/components/tag';
import { SMTTooltipDirective } from '@shared/ui-kit/directives/tooltip/tooltip.directive';
import { UiLocalTableComponent } from '@shared/ui/ui-local-table.component';
import { isStale, problemLines } from '../refs/sbp-ref-draft';
import { SbpColumnChange, SbpColumnsView, SbpLoadColumn, SbpLoadsApiService } from '../sbp-loads.api';
import { SbpColumnSetupComponent, SbpColumnSetupData } from './column-setup.component';
import {
  SBP_PLAIN_ROLES,
  SBP_SKIP,
  SbpColumnPart,
  applyToMarked,
  bookOf,
  columnsReady,
  countColumns,
  exampleText,
  hideOthers,
  inConflict,
  isLink,
  lettersText,
  ratioText,
  emptyModeOf,
  reportNameOf,
  settingParts,
  whatIcon,
} from './sbp-columns';

/**
 * The step "what every column holds" of the wizard that loads a data file. The program says of every column what
 * it is — a link to a reference book, a number, a date, a number of a document, a text, a value the file works out
 * itself — and a person corrects it. A column is one line of text in the table; its fields stand in the side panel
 * "set up the column". Every change goes to the server at once, and the server answers with the columns as they
 * stand: a link that turned to another book comes back with its settings found anew.
 */
@Component({
  selector: 'app-sbp-upload-columns',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    TranslatePipe,
    UiLocalTableComponent,
    SMTAlertComponent,
    SMTButtonComponent,
    SMTCheckboxComponent,
    SMTSelectComponent,
    SMTTagComponent,
    SMTTooltipDirective,
  ],
  templateUrl: './upload-columns.component.html',
  styleUrl: '../sbp.css',
})
export class SbpUploadColumnsComponent {
  private readonly api = inject(SbpLoadsApiService);
  private readonly i18n = inject(I18nService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly drawer = inject(SMTDrawerService);

  readonly loadId = input.required<number>();
  /** The letters of the column whose panel is opened as soon as the columns are read; nothing — none is. */
  readonly openFor = input<string | null>(null);
  /** Whether a person may go on from the step. */
  readonly ready = output<boolean>();

  private readonly markHead = viewChild.required<TemplateRef<never>>('markHead');
  private readonly markCell = viewChild.required<TemplateRef<unknown>>('markCell');
  private readonly nameCell = viewChild.required<TemplateRef<unknown>>('nameCell');
  private readonly reportCell = viewChild.required<TemplateRef<unknown>>('reportCell');
  private readonly whatCell = viewChild.required<TemplateRef<unknown>>('whatCell');
  private readonly settingsCell = viewChild.required<TemplateRef<unknown>>('settingsCell');
  private readonly examplesCell = viewChild.required<TemplateRef<unknown>>('examplesCell');
  private readonly setupCell = viewChild.required<TemplateRef<unknown>>('setupCell');

  protected readonly view = signal<SbpColumnsView | null>(null);
  protected readonly busy = signal(false);
  protected readonly errors = signal<string[]>([]);
  /** Moves on with every refused change: the fields of the side panel are drawn anew and show what the load holds. */
  protected readonly redraw = signal(0);
  /** The letters of the columns marked with their checkboxes. */
  protected readonly marked = signal<ReadonlySet<string>>(new Set());
  /** The columns that are not loaded are folded away. */
  protected readonly foldSkipped = signal(false);
  /** The choice of "what it is" for all the marked columns. */
  protected readonly bulkChoice = signal('');
  /** The letters of the column the side panel shows. */
  private readonly setupLetters = signal('');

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

  /** "What it is" for the marked columns: a link to a book, a plain kind, or "not loaded". */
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

  /** The columns, a line of text each, as the table of the kit shows them. */
  protected readonly tableConfig = computed<TableConfig<SbpLoadColumn>>(() => ({
    trackBy: (_index, column) => column.letters,
    ariaLabel: this.i18n.translate('sbp.upload.step.columns'),
    layout: 'fit',
    columns: {
      mark: {
        header: { type: 'templateRef', value: this.markHead },
        content: { type: 'templateRef', value: this.markCell },
        width: '7%',
      },
      name: { ...this.tableColumn('sbp.cols.th.file_name', this.nameCell), width: '19%' },
      what: { ...this.tableColumn('sbp.cols.th.what', this.whatCell), width: '17%' },
      report: { ...this.tableColumn('sbp.cols.th.report_name', this.reportCell), width: '17%' },
      settings: { ...this.tableColumn('sbp.cols.th.settings', this.settingsCell), width: '22%' },
      examples: { ...this.tableColumn('sbp.cols.th.examples', this.examplesCell), width: '13%' },
      setup: {
        header: { type: 'primitive', value: '' },
        content: { type: 'templateRef', value: this.setupCell },
        width: '5%',
      },
    },
    columnsOrder: ['mark', 'name', 'what', 'report', 'settings', 'examples', 'setup'],
  }));

  private panel: SMTDrawerRef | null = null;
  /** The column the panel was opened for on the word of the check: it is opened once. */
  private openedFor: string | null = null;

  constructor() {
    effect(() => {
      const id = this.loadId();
      untracked(() => {
        this.marked.set(new Set());
        this.run(this.api.columns(id));
      });
    });
    effect(() => {
      const letters = this.openFor();
      const view = this.view();
      if (!letters || !view || this.openedFor === letters) return;
      this.openedFor = letters;
      if (view.columns.some((column) => column.letters === letters)) untracked(() => this.openSetup(letters));
    });
    this.destroyRef.onDestroy(() => this.panel?.close());
  }

  protected link(column: SbpLoadColumn): boolean {
    return isLink(column);
  }

  protected icon(column: SbpLoadColumn): string {
    return whatIcon(column);
  }

  /** "What it is" of a column, in words. */
  protected whatText(column: SbpLoadColumn): string {
    if (column.hidden) return this.i18n.translate('sbp.cols.role.skip');
    const view = this.view();
    const book = view ? bookOf(view, column) : null;
    if (book) return this.i18n.translate('sbp.cols.role.book', { name: book.name });
    if (column.role !== 'calc') return this.i18n.translate(`sbp.cols.role.${column.role}`);
    const formula = column.formula;
    return formula?.kind === 'sum'
      ? this.i18n.translate('sbp.cols.role.calc_sum', { cols: lettersText(formula.cols ?? []).text })
      : this.i18n.translate('sbp.cols.role.calc_ratio', { formula: formula ? ratioText(formula) : '' });
  }

  /** The settings of a column its line names, joined with a dot. */
  protected settingsText(column: SbpLoadColumn): string {
    const view = this.view();
    if (!view) return '';
    return settingParts(view, column)
      .map((part) => this.partText(part))
      .join(' · ');
  }

  protected conflicting(column: SbpLoadColumn): boolean {
    const view = this.view();
    return !!view && inConflict(view, column);
  }

  /** The empty cells of a link: what becomes of their rows is the choice a person makes in the panel. */
  protected emptyCells(column: SbpLoadColumn): number {
    return isLink(column) ? (this.view()?.empty[column.letters] ?? 0) : 0;
  }

  /** Over the count of empty cells: what becomes of their rows. */
  protected emptyTitle(column: SbpLoadColumn): string {
    const mode = emptyModeOf(column);
    if (mode === 'spare' && column.fb) return this.i18n.translate('sbp.cols.detail.backup', { col: column.fb });
    return this.i18n.translate(mode === 'skip' ? 'sbp.cols.empty.not_loaded' : 'sbp.cols.empty.loaded_empty');
  }

  /** The name a column has in reports: of a link — the name of its field, of any other — its own. */
  protected reportName(column: SbpLoadColumn): string {
    const view = this.view();
    return view ? reportNameOf(view, column) : column.name;
  }

  /** A person gave the column another name than the file does; a link goes by the name of its field, not by this. */
  protected renamed(column: SbpLoadColumn): boolean {
    return !column.hidden && column.role !== 'calc' && !isLink(column) && column.name !== column.fileName;
  }

  /** Why the program made the column a text; empty — it says nothing. */
  protected noteText(column: SbpLoadColumn): string {
    const note = column.note;
    if (column.hidden || column.role !== 'text' || !note) return '';
    const key = note.code === 'key_exists' && note.args['keyBook'] ? 'key_exists_via' : note.code;
    return this.i18n.translate(`sbp.cols.note.${key}`, note.args);
  }

  protected bookNames(ids: number[]): string {
    const books = this.view()?.books ?? [];
    return ids
      .map((id) => books.find((book) => book.id === id)?.name ?? '')
      .filter((name) => name !== '')
      .map((name) => `«${name}»`)
      .join(' / ');
  }

  /** The first values of a column, joined with a dot; a long fraction is shown as a number is read. */
  protected examples(column: SbpLoadColumn): string {
    const lang = this.i18n.currentLang();
    return column.examples.map((value) => exampleText(value, lang)).join(' · ');
  }

  /** Opens the side panel with every field of the column. */
  protected openSetup(letters: string): void {
    this.setupLetters.set(letters);
    this.panel?.close();
    const data: SbpColumnSetupData = {
      view: this.view,
      shown: this.shown,
      letters: this.setupLetters,
      busy: this.busy,
      errors: this.errors,
      redraw: this.redraw,
      change: (changes) => this.change(changes),
    };
    this.panel = this.drawer.open(SbpColumnSetupComponent, {
      title: this.i18n.translate('sbp.cols.setup.title'),
      width: '440px',
      closeOnBackdropClick: true,
      data,
    });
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

  private partText(part: SbpColumnPart): string {
    return 'text' in part ? part.text : this.i18n.translate(part.key, part.args);
  }

  private tableColumn(key: string, template: Signal<TemplateRef<unknown>>): ColumnInfo<SbpLoadColumn> {
    return {
      header: { type: 'primitive', value: this.i18n.translate(key) },
      content: { type: 'templateRef', value: template },
    };
  }

  private change(columns: SbpColumnChange[]): void {
    if (this.busy() || columns.length === 0) return;
    this.run(this.api.changeColumns(this.loadId(), columns));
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
