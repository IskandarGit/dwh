import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  TemplateRef,
  computed,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ProblemDetail } from '@core/models/common.models';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { SMTAlertComponent } from '@shared/ui-kit/components/alert';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMTControlComponent } from '@shared/ui-kit/components/forms/control';
import { SMTSelectComponent, SMTSelectOption } from '@shared/ui-kit/components/forms/select';
import { SMTDialogComponent, SMTDialogContentDirective } from '@shared/ui-kit/components/modal';
import { SMTTagComponent } from '@shared/ui-kit/components/tag';
import { TableConfig } from '@shared/ui-kit/components/table/table.types';
import { UiFormActionsComponent } from '@shared/ui/ui-form-actions.component';
import { UiLocalTableComponent } from '@shared/ui/ui-local-table.component';
import { SbpColumn, SbpRef, SbpRefsApiService, SbpSheetImport, SbpSheetPreview } from '../sbp-refs.api';
import { problemLines } from './sbp-ref-draft';
import {
  SbpMappingNote,
  SbpSheetTarget,
  guessTargets,
  guessWords,
  isMappingProblem,
  mappingNotes,
  sheetMapping,
} from './sbp-ref-import';

/** A refused row of the sheet with its reasons in the language of the screen. */
interface RefusedLine {
  rowNo: number;
  text: string;
}

/**
 * "Load an Excel sheet": a person picks an .xlsx file and a sheet, says what each column of the sheet is, and the
 * server adds the rows. A row is either added or listed here with the reason it was refused. Used by the rows step
 * of the "new book" window and by the page of a book.
 */
@Component({
  selector: 'app-sbp-ref-import',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    TranslatePipe,
    SMTAlertComponent,
    SMTButtonComponent,
    SMTControlComponent,
    SMTSelectComponent,
    SMTTagComponent,
    SMTDialogComponent,
    SMTDialogContentDirective,
    UiFormActionsComponent,
    UiLocalTableComponent,
  ],
  templateUrl: './ref-import.component.html',
  styleUrl: '../sbp.css',
})
export class SbpRefImportComponent {
  private readonly api = inject(SbpRefsApiService);
  private readonly i18n = inject(I18nService);
  private readonly destroyRef = inject(DestroyRef);

  readonly ref = input.required<SbpRef>();

  /** The look of the button that starts it: the page of a book shows a small one. */
  readonly small = input(false);

  /** The book after rows (and maybe columns) were added. */
  readonly loaded = output<SbpRef>();

  private readonly refusedRowCell = viewChild.required<TemplateRef<unknown>>('refusedRowCell');

  protected readonly open = signal(false);
  protected readonly fileName = signal('');
  protected readonly preview = signal<SbpSheetPreview | null>(null);
  protected readonly targets = signal<Record<number, SbpSheetTarget>>({});
  protected readonly busy = signal<'reading' | 'running' | null>(null);
  protected readonly errors = signal<string[]>([]);
  protected readonly result = signal<SbpSheetImport | null>(null);

  protected readonly ownColumns = computed<SbpColumn[]>(() => this.ref().columns.filter((column) => !column.hidden));
  protected readonly refused = computed<RefusedLine[]>(() =>
    (this.result()?.refused ?? []).map((row) => ({
      rowNo: row.rowNo,
      text: row.reasons.map((reason) => this.i18n.translate(reason.messageKey, reason.params)).join('; '),
    })),
  );

  /** What the program does itself: the sheet has no column for the code or for the name. */
  protected readonly notes = computed<SbpMappingNote[]>(() =>
    mappingNotes(this.preview()?.columns ?? [], this.targets()),
  );

  protected readonly sheetOptions = computed<SMTSelectOption<string>[]>(() =>
    (this.preview()?.sheets ?? []).map((name) => ({ id: name, label: name })),
  );

  /** What a column of the sheet may become: the code, the name, an own column, a new column, or nothing. */
  protected readonly targetOptions = computed<SMTSelectOption<SbpSheetTarget>[]>(() => {
    this.i18n.currentLang();
    const own = this.ownColumns().map((column) => ({
      id: `col:${column.id}` as SbpSheetTarget,
      label: this.i18n.translate('sbp.import.target.column', { name: column.name }),
    }));
    return [
      { id: 'code', label: this.i18n.translate('sbp.import.target.code') },
      { id: 'name', label: this.i18n.translate('sbp.import.target.name') },
      ...own,
      { id: 'new', label: this.i18n.translate('sbp.import.target.new') },
      { id: 'skip', label: this.i18n.translate('sbp.import.target.skip') },
    ];
  });

  /** The rows of the sheet that were not added, as the table of the kit shows them. */
  protected readonly refusedConfig = computed<TableConfig<RefusedLine>>(() => ({
    trackBy: (_index, line) => line.rowNo,
    ariaLabel: this.i18n.translate('sbp.import.refused_title'),
    layout: 'fit',
    columns: {
      row: {
        header: { type: 'primitive', value: this.i18n.translate('sbp.import.col.row') },
        content: { type: 'templateRef', value: this.refusedRowCell },
        width: '120px',
        align: 'right',
      },
      reason: {
        header: { type: 'primitive', value: this.i18n.translate('sbp.import.col.reason') },
        content: { type: 'primitive', value: (line) => line.text },
      },
    },
    columnsOrder: ['row', 'reason'],
  }));

  private file: File | null = null;

  protected onFile(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0] ?? null;
    // The same file may be picked again after it was corrected in Excel.
    input.value = '';
    if (!file) return;
    this.file = file;
    this.fileName.set(file.name);
    this.preview.set(null);
    this.result.set(null);
    this.errors.set([]);
    this.open.set(true);
    this.readSheet('');
  }

  protected onSheet(sheet: string): void {
    if (sheet !== this.preview()?.sheet) this.readSheet(sheet);
  }

  protected target(index: number): SbpSheetTarget {
    return this.targets()[index] ?? 'skip';
  }

  protected setTarget(index: number, value: SbpSheetTarget): void {
    this.targets.update((targets) => ({ ...targets, [index]: value }));
    this.errors.set([]);
  }

  protected run(): void {
    const preview = this.preview();
    if (!preview || !this.file || this.busy()) return;
    const mapping = sheetMapping(preview.sheet, preview.columns, this.targets());
    if (isMappingProblem(mapping)) {
      this.errors.set([this.i18n.translate(mapping.key, { name: mapping.name })]);
      return;
    }
    this.busy.set('running');
    this.errors.set([]);
    this.api
      .importSheet(this.ref().id, this.file, mapping)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (result) => {
          this.busy.set(null);
          this.result.set(result);
          this.loaded.emit(result.ref);
        },
        error: (problem: ProblemDetail) => {
          this.busy.set(null);
          this.errors.set(problemLines(problem));
        },
      });
  }

  protected close(): void {
    if (this.busy() === 'running') return;
    this.open.set(false);
    this.file = null;
  }

  private readSheet(sheet: string): void {
    if (!this.file) return;
    this.busy.set('reading');
    this.errors.set([]);
    this.api
      .previewSheet(this.ref().id, this.file, sheet)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (preview) => {
          this.busy.set(null);
          this.preview.set(preview);
          this.targets.set(
            guessTargets(preview.columns, this.ref().columns, {
              code: guessWords(this.i18n.translate('sbp.import.guess.code')),
              name: guessWords(this.i18n.translate('sbp.import.guess.name')),
            }),
          );
        },
        error: (problem: ProblemDetail) => {
          this.busy.set(null);
          this.errors.set(problemLines(problem));
        },
      });
  }
}
