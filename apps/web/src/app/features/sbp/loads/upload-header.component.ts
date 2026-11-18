import {
  ChangeDetectionStrategy,
  Component,
  Signal,
  TemplateRef,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { ProblemDetail } from '@core/models/common.models';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { SMTAlertComponent } from '@shared/ui-kit/components/alert';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMTControlComponent } from '@shared/ui-kit/components/forms/control';
import { SMTInputComponent } from '@shared/ui-kit/components/forms/input';
import { ColumnInfo, TableConfig } from '@shared/ui-kit/components/table/table.types';
import { UiLocalTableComponent } from '@shared/ui/ui-local-table.component';
import { SbpCut, SbpLoad, SbpSheetColumn, SbpSheetView } from '../sbp-loads.api';
import { exampleText } from './sbp-columns';
import { headerMoved, lastRowOf, leftOfHeader, placeChanged } from './sbp-upload';
import { SbpUploadCutComponent } from './upload-cut.component';

/** The place of the header as a person typed it. */
export interface SbpHeaderTyped {
  firstCell: string;
  lastRow: number | null;
}

/**
 * The step "where the header and the data are" of the wizard that loads a data file: the first cell and the last
 * row of the header, the cut of the sheet that is loaded, the top of the sheet as Excel shows it and the columns the
 * header names. The wizard owns the load and sends the place of the header to the server; the step shows what the
 * load holds and says what a person typed.
 */
@Component({
  selector: 'app-sbp-upload-header',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    TranslatePipe,
    UiLocalTableComponent,
    SMTAlertComponent,
    SMTButtonComponent,
    SMTControlComponent,
    SMTInputComponent,
    SbpUploadCutComponent,
  ],
  templateUrl: './upload-header.component.html',
  styleUrl: '../sbp.css',
})
export class SbpUploadHeaderComponent {
  private readonly i18n = inject(I18nService);

  readonly load = input.required<SbpLoad>();
  /** The wizard waits for the server: nothing can be changed. */
  readonly busy = input(false);
  /** The place of the header is being applied. */
  readonly applying = input(false);
  /** A person applies the place of the header typed in the fields. */
  readonly place = output<SbpHeaderTyped>();
  /** A refusal of the server, in its words. */
  readonly failed = output<ProblemDetail>();
  /** A part of the step waits for the server: the wizard does not leave the step meanwhile. */
  readonly working = output<boolean>();

  private readonly columnLettersCell = viewChild.required<TemplateRef<unknown>>('columnLettersCell');
  private readonly columnNameCell = viewChild.required<TemplateRef<unknown>>('columnNameCell');
  private readonly columnExamplesCell = viewChild.required<TemplateRef<unknown>>('columnExamplesCell');

  /** The first cell and the last row of the header as typed; applied with the button. */
  protected readonly firstCell = signal('');
  protected readonly lastRow = signal('');
  /** The cut of the sheet that is loaded; null — the sheet has no cuts. */
  protected readonly cut = signal<SbpCut | null>(null);

  protected readonly view = computed<SbpSheetView | null>(() => this.load().sheetView ?? null);
  protected readonly moved = computed(() => {
    const view = this.view();
    return !!view && headerMoved(view);
  });
  protected readonly canApply = computed(
    () => !this.busy() && placeChanged(this.view()?.header ?? null, this.firstCell(), this.lastRow()),
  );
  /** The place of the header as the load holds it: the cuts are read anew when it changes. */
  protected readonly placeKey = computed(() => {
    const header = this.view()?.header;
    return header ? `${this.load().sheet}:${header.firstCell}:${header.lastRow}` : '';
  });

  /** The columns the header of the sheet names, as the table of the kit shows them. */
  protected readonly columnsConfig = computed<TableConfig<SbpSheetColumn>>(() => ({
    trackBy: (_index, column) => column.index,
    ariaLabel: this.i18n.translate('sbp.upload.step.columns'),
    layout: 'fit',
    columns: {
      letters: { ...this.tableColumn('sbp.upload.col.letters', this.columnLettersCell), width: '110px' },
      name: this.tableColumn('sbp.upload.col.name', this.columnNameCell),
      examples: this.tableColumn('sbp.upload.col.examples', this.columnExamplesCell),
      filled: {
        header: { type: 'primitive', value: this.i18n.translate('sbp.upload.col.filled') },
        content: { type: 'primitive', value: (column) => column.filled },
        width: '180px',
        align: 'right',
      },
    },
    columnsOrder: ['letters', 'name', 'examples', 'filled'],
  }));

  constructor() {
    // The fields show the place the load holds: after it is applied, and when another sheet is chosen.
    effect(() => {
      const header = this.view()?.header ?? null;
      this.firstCell.set(header?.firstCell ?? '');
      this.lastRow.set(header ? String(header.lastRow) : '');
      if (!header) this.cut.set(null);
    });
  }

  protected setFirstCell(event: Event): void {
    this.firstCell.set((event.target as HTMLInputElement).value);
  }

  protected setLastRow(event: Event): void {
    this.lastRow.set((event.target as HTMLInputElement).value);
  }

  protected apply(): void {
    if (this.canApply()) this.place.emit({ firstCell: this.firstCell().trim(), lastRow: lastRowOf(this.lastRow()) });
  }

  /** The first values of a column, joined with a dot; a long fraction is shown as a number is read. */
  protected examples(column: SbpSheetColumn): string {
    const lang = this.i18n.currentLang();
    return column.examples.map((value) => exampleText(value, lang)).join(' · ');
  }

  protected isLeft(column: number): boolean {
    const view = this.view();
    return !!view && leftOfHeader(view, column);
  }

  private tableColumn(key: string, template: Signal<TemplateRef<unknown>>): ColumnInfo<SbpSheetColumn> {
    return {
      header: { type: 'primitive', value: this.i18n.translate(key) },
      content: { type: 'templateRef', value: template },
    };
  }
}
