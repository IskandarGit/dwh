import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { SMTControlComponent } from '@shared/ui-kit/components/forms/control';
import { SMTSelectComponent, SMTSelectOption } from '@shared/ui-kit/components/forms/select';
import { SMTTagComponent } from '@shared/ui-kit/components/tag';
import { SMTTooltipDirective } from '@shared/ui-kit/directives/tooltip/tooltip.directive';
import { SbpMeasureLine, SbpMeasureOption } from '../sbp-loads.api';
import { SBP_MEASURE_AS_HEADER, measureChoice, measureChoices } from './sbp-measures';

/** The measure a person chose for the columns a line stands for; an empty text — the one the header names. */
export interface SbpMeasurePick {
  letters: string;
  measure: string;
}

/**
 * The measures of a sheet, a field per measure, named by what the header calls it: in which measure its columns
 * count in reports. Two files may call one measure by different words; here a person says that the measure of this
 * sheet is one the loaded files already have, and its numbers then stand together with theirs. The fields stand in
 * the row of fields of the screen that shows them; how many columns a measure has and what a measure is for is
 * said by the sign at the label of the field, where the mark of a measure that stands apart is too.
 */
@Component({
  selector: 'app-sbp-measures',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [TranslatePipe, SMTControlComponent, SMTSelectComponent, SMTTagComponent, SMTTooltipDirective],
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

  /** What the sign at the label says: under which name the numbers stand in reports, and in how many columns. */
  protected hint(line: SbpMeasureLine): string {
    return this.i18n.translate(line.id ? 'sbp.measures.hint_id' : 'sbp.measures.hint', {
      name: line.header,
      n: line.columns,
    });
  }

  protected chosen(line: SbpMeasureLine): string {
    return measureChoice(line, this.options());
  }

  protected onPick(line: SbpMeasureLine, choice: string | null): void {
    if (!choice || choice === this.chosen(line)) return;
    this.pick.emit({ letters: line.letters, measure: choice === SBP_MEASURE_AS_HEADER ? '' : choice });
  }
}
