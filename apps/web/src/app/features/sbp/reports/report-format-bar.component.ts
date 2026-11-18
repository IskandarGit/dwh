import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMTSelectComponent, SMTSelectOption } from '@shared/ui-kit/components/forms/select';
import { SbpFormatsView } from './sbp-reports.api';

/**
 * The format of a report, in the head of its card: the format in force — one for all the reports of the
 * organization — to choose from the formats of the program and the ones the organization saved; the button that
 * opens the panel "format"; a note of what is changed and not saved yet; and the way back to the standard format,
 * in sight only while the format on the screen is not the standard one. A person without the right to change the
 * format of the organization sees no list: the reports are simply shown in the format chosen.
 */
@Component({
  selector: 'app-sbp-report-format-bar',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [TranslatePipe, SMTButtonComponent, SMTSelectComponent],
  styleUrls: ['../sbp.css', './sbp-report-format.css', './sbp-reports.css'],
  template: `
    <div class="sbp-rpt-tools" data-testid="sbp-fmt-bar">
      @if (note(); as text) {
        <span class="sbp-fmt-bar__note" data-testid="sbp-fmt-note">{{ text }}</span>
      }
      @if (canOrg() && !plain()) {
        <button
          smt-button
          type="button"
          smtVariant="ghost"
          smtSize="sm"
          smtIcon="restart_alt"
          data-testid="sbp-fmt-standard"
          [disabled]="busy()"
          (click)="standard.emit()"
        >
          {{ 'sbp.reports.format.standard_back' | t }}
        </button>
      }
      @if (canOrg()) {
        <smt-select
          class="sbp-rpt-tools__look"
          smtTriggerId="sbp-fmt-look-field"
          data-testid="sbp-fmt-look"
          [options]="options()"
          [allowClear]="false"
          [disabled]="busy()"
          [ariaLabel]="'sbp.reports.format.look' | t"
          [value]="lookId()"
          (valueChange)="pick($event)"
        />
      }
      @if (canOrg() || canRep()) {
        <button
          smt-button
          type="button"
          smtSize="sm"
          smtIcon="format_paint"
          smtIconOnly
          data-testid="sbp-fmt-toggle"
          [smtVariant]="open() ? 'primary' : 'ghost'"
          [attr.aria-pressed]="open()"
          [attr.aria-label]="'sbp.reports.format.button' | t"
          [attr.title]="'sbp.reports.format.button' | t"
          (click)="toggled.emit()"
        ></button>
      }
    </div>
  `,
})
export class SbpReportFormatBarComponent {
  private readonly i18n = inject(I18nService);

  /** The formats to choose from; null — not read yet. */
  readonly formats = input<SbpFormatsView | null>(null);
  /** The id of the format on the screen. */
  readonly lookId = input('');
  /** The panel "format" is open. */
  readonly open = input(false);
  readonly canOrg = input(false);
  readonly canRep = input(false);
  /** The format of the organization is changed and not saved yet. */
  readonly changed = input(false);
  /** How many things the report changes over the format of the organization. */
  readonly own = input(0);
  readonly busy = input(false);

  readonly chosen = output<string>();
  readonly toggled = output<void>();
  readonly standard = output<void>();

  protected readonly options = computed<SMTSelectOption<string>[]>(() => {
    const formats = this.formats();
    if (!formats) return [];
    const saved = this.i18n.translate('sbp.reports.format.saved_look');
    return [
      ...formats.presets.map((preset) => ({
        id: preset.id,
        label: this.i18n.translate(`sbp.reports.format.preset.${preset.id}`),
      })),
      ...formats.saved.map((format) => ({ id: format.id, label: format.name, subLabel: saved })),
    ];
  });

  /** The standard format — the first of the formats of the program — is on the screen with nothing changed over it. */
  protected readonly plain = computed(() => {
    const standard = this.formats()?.presets[0]?.id;
    return !!standard && this.lookId() === standard && !this.changed() && !this.own();
  });

  /** What is changed and not saved yet, in words; empty — nothing. */
  protected readonly note = computed(() => {
    const parts: string[] = [];
    if (this.changed()) parts.push(this.i18n.translate('sbp.reports.format.changed'));
    if (this.own()) parts.push(this.i18n.translate('sbp.reports.format.own_n', { n: this.own() }));
    return parts.join(' · ');
  });

  protected pick(id: string | null): void {
    if (id && id !== this.lookId()) this.chosen.emit(id);
  }
}
