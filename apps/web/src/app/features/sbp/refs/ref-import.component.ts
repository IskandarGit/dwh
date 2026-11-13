import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, input, output, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ProblemDetail } from '@core/models/common.models';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMTDialogComponent, SMTDialogContentDirective } from '@shared/ui-kit/components/modal';
import { SbpColumn, SbpRef, SbpRefsApiService, SbpSheetImport, SbpSheetPreview } from '../sbp-refs.api';
import { problemLines } from './sbp-ref-draft';
import { SbpSheetTarget, guessTargets, guessWords, isMappingProblem, sheetMapping } from './sbp-ref-import';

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
  imports: [TranslatePipe, SMTButtonComponent, SMTDialogComponent, SMTDialogContentDirective],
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

  protected onSheet(event: Event): void {
    this.readSheet((event.target as HTMLSelectElement).value);
  }

  protected target(index: number): SbpSheetTarget {
    return this.targets()[index] ?? 'skip';
  }

  protected setTarget(index: number, event: Event): void {
    const value = (event.target as HTMLSelectElement).value as SbpSheetTarget;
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
