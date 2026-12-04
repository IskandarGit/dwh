import { ChangeDetectionStrategy, Component, computed, effect, input, output, signal } from '@angular/core';
import { ProblemDetail } from '@core/models/common.models';
import { TranslatePipe } from '@core/services/i18n.service';
import { SMTAlertComponent } from '@shared/ui-kit/components/alert';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMTControlComponent } from '@shared/ui-kit/components/forms/control';
import { SMTInputComponent } from '@shared/ui-kit/components/forms/input';
import { SbpLoad, SbpSheetView } from '../sbp-loads.api';
import { headerMoved, lastRowOf, leftOfHeader, placeChanged } from './sbp-upload';
import { SbpUploadCutComponent } from './upload-cut.component';

/** The place of the header as a person typed it. */
export interface SbpHeaderTyped {
  firstCell: string;
  lastRow: number | null;
}

/**
 * The step "where the header and the data are" of the wizard that loads a data file: the first cell and the last
 * row of the header, the cut of the sheet that is loaded and the top of the sheet as Excel shows it. The wizard owns
 * the load and sends the place of the header to the server; the step shows what the load holds and says what a person
 * typed. What each column is stands at the next step, and the name of the sheet — in the head of the wizard.
 */
@Component({
  selector: 'app-sbp-upload-header',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    TranslatePipe,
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

  /** The first cell and the last row of the header as typed; applied with the button. */
  protected readonly firstCell = signal('');
  protected readonly lastRow = signal('');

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

  constructor() {
    // The fields show the place the load holds: after it is applied, and when another sheet is chosen.
    effect(() => {
      const header = this.view()?.header ?? null;
      this.firstCell.set(header?.firstCell ?? '');
      this.lastRow.set(header ? String(header.lastRow) : '');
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

  protected isLeft(column: number): boolean {
    const view = this.view();
    return !!view && leftOfHeader(view, column);
  }
}
