import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { TranslatePipe } from '@core/services/i18n.service';

const HEX = /^#[0-9a-f]{6}$/i;

/**
 * A colour of a part of a report: the colours offered, each a button of that colour; "none" before them; and any
 * other colour from the picker of the browser. The palette of the kit names ten strong hues for marks and icons;
 * a fill of a cell under black text and a colour of text are other sets, so they are offered here.
 */
@Component({
  selector: 'app-sbp-format-color',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [TranslatePipe],
  styleUrls: ['./sbp-report-format.css'],
  template: `
    <button
      type="button"
      class="sbp-fmt-color__swatch sbp-fmt-color__swatch--none"
      [class.sbp-fmt-color__swatch--on]="!value()"
      [attr.data-testid]="testId() ? testId() + '-none' : null"
      [attr.aria-pressed]="!value()"
      [attr.aria-label]="noneLabel()"
      [attr.title]="noneLabel()"
      [disabled]="disabled()"
      (click)="picked.emit('')"
    ></button>
    @for (color of colors(); track color) {
      <button
        type="button"
        class="sbp-fmt-color__swatch"
        [class.sbp-fmt-color__swatch--on]="chosen() === color"
        [style.background-color]="color"
        [attr.data-testid]="testId() ? testId() + '-swatch' : null"
        [attr.data-color]="color"
        [attr.aria-pressed]="chosen() === color"
        [attr.aria-label]="label() + ' ' + color"
        [attr.title]="color"
        [disabled]="disabled()"
        (click)="picked.emit(color)"
      ></button>
    }
    <input
      type="color"
      class="sbp-fmt-color__own"
      data-smt-field-part
      [attr.data-testid]="testId() ? testId() + '-own' : null"
      [attr.aria-label]="label() + ': ' + ('sbp.reports.format.other_color' | t)"
      [attr.title]="'sbp.reports.format.other_color' | t"
      [value]="own()"
      [disabled]="disabled()"
      (input)="typed($event)"
    />
  `,
  host: { class: 'sbp-fmt-color', role: 'group', '[attr.aria-label]': 'label()' },
})
export class SbpFormatColorComponent {
  /** Names the group for a screen reader: "fill of cells", "colour of text". */
  readonly label = input.required<string>();
  /** What "none" means here: "no fill", "as everywhere". */
  readonly noneLabel = input.required<string>();
  readonly colors = input.required<readonly string[]>();
  /** The colour set, "#RRGGBB"; empty or null — none. */
  readonly value = input<string | null>(null);
  readonly disabled = input(false);
  readonly testId = input<string | null>(null);

  /** The colour picked, "#RRGGBB" in capital letters; empty — none. */
  readonly picked = output<string>();

  protected readonly chosen = computed(() => (this.value() ?? '').toUpperCase());
  /** What the picker of the browser stands at: the colour set, or white. */
  protected readonly own = computed(() =>
    HEX.test(this.value() ?? '') ? String(this.value()).toLowerCase() : '#ffffff',
  );

  protected typed(event: Event): void {
    const color = (event.target as HTMLInputElement).value;
    if (HEX.test(color)) this.picked.emit(color.toUpperCase());
  }
}
