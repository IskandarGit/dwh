import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

/**
 * A slider for one number of a format — the size of the letters, the height of a row, the width of a column — with
 * the number beside it. The kit has a slider for a band of two numbers only. The report follows the thumb while
 * it moves, so a person sees the size they are choosing.
 */
@Component({
  selector: 'app-sbp-format-slider',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['./sbp-report-format.css'],
  template: `
    <input
      type="range"
      class="sbp-fmt-slider__thumb"
      data-smt-field-part
      [attr.aria-label]="label()"
      [attr.data-testid]="testId()"
      [min]="min()"
      [max]="max()"
      [step]="step()"
      [value]="value()"
      [disabled]="disabled()"
      (input)="moved($event)"
    />
    <output class="sbp-fmt-slider__value" aria-hidden="true">{{ value() }}</output>
  `,
  host: { class: 'sbp-fmt-slider' },
})
export class SbpFormatSliderComponent {
  /** Names the slider for a screen reader. */
  readonly label = input.required<string>();
  readonly min = input.required<number>();
  readonly max = input.required<number>();
  readonly value = input.required<number>();
  readonly step = input(1);
  readonly disabled = input(false);
  readonly testId = input<string | null>(null);

  /** The number under the thumb, at every move of it. */
  readonly changed = output<number>();

  protected moved(event: Event): void {
    this.changed.emit(Number((event.target as HTMLInputElement).value));
  }
}
