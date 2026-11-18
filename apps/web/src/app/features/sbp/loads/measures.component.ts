import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { SMTSelectComponent, SMTSelectOption } from '@shared/ui-kit/components/forms/select';
import { SbpMeasureLine, SbpMeasureOption } from '../sbp-loads.api';
import { SBP_MEASURE_AS_HEADER, measureChoice, measureChoices } from './sbp-measures';

/** The measure a person chose for the columns a line stands for; an empty text — the one the header names. */
export interface SbpMeasurePick {
  letters: string;
  measure: string;
}

/**
 * The measures of a sheet, a line per measure: what the header calls it, how many columns it has and in which
 * measure they count in reports. Two files may call one measure by different words; here a person says that the
 * measure of this sheet is one the loaded files already have, and its numbers then stand together with theirs.
 */
@Component({
  selector: 'app-sbp-measures',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [TranslatePipe, SMTSelectComponent],
  templateUrl: './measures.component.html',
  styleUrl: '../sbp.css',
})
export class SbpMeasuresComponent {
  private readonly i18n = inject(I18nService);

  readonly lines = input.required<SbpMeasureLine[]>();
  readonly options = input.required<SbpMeasureOption[]>();
  /** A person may choose; otherwise the lines are only read. */
  readonly editable = input(true);
  readonly disabled = input(false);
  readonly pick = output<SbpMeasurePick>();

  /** What a line may count in, by the letters of the line: as the header names it, or a measure of the files. */
  protected readonly choices = computed<Record<string, SMTSelectOption<string>[]>>(() => {
    this.i18n.currentLang();
    const options = this.options();
    return Object.fromEntries(
      this.lines().map((line) => [
        line.letters,
        [
          { id: SBP_MEASURE_AS_HEADER, label: this.i18n.translate('sbp.measures.as_header', { name: line.header }) },
          ...measureChoices(line, options).map((name) => ({ id: name, label: name })),
        ],
      ]),
    );
  });

  protected chosen(line: SbpMeasureLine): string {
    return measureChoice(line, this.options());
  }

  protected onPick(line: SbpMeasureLine, choice: string | null): void {
    if (!choice || choice === this.chosen(line)) return;
    this.pick.emit({ letters: line.letters, measure: choice === SBP_MEASURE_AS_HEADER ? '' : choice });
  }
}
