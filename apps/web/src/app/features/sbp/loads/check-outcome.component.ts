import { formatDate } from '@angular/common';
import { ChangeDetectionStrategy, Component, LOCALE_ID, computed, inject, input, output } from '@angular/core';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMTTooltipDirective } from '@shared/ui-kit/directives/tooltip/tooltip.directive';
import { SbpCheckView } from '../sbp-loads.api';
import { SbpCheckText, SbpOutKind, SbpOutLine, outcomeLines } from './sbp-check';

/** A part of a line as it is written: its text and, when there is one, the explanation read over it. */
interface OutPart {
  text: string;
  tip: string;
  testId: string | null;
}

/** A line of the outcome as it is drawn. */
interface OutLine {
  kind: SbpOutKind;
  id: string;
  tone: SbpOutLine['tone'];
  icon: string;
  lead: string;
  parts: OutPart[];
}

const ICONS: Record<SbpOutLine['tone'], string> = {
  ok: 'task_alt',
  info: 'info',
  warn: 'report',
  bad: 'report',
  quiet: 'do_not_disturb_on',
};

/** The names the leads of the lines are found by; three of them are the names the old line of the outcome had. */
const LEAD_IDS: Record<SbpOutKind, string> = {
  load: 'sbp-check-loaded',
  empty: 'sbp-check-empty-field',
  spare: 'sbp-check-via-spare',
  rejected: 'sbp-check-rejected-count',
  sum: 'sbp-check-sum',
  total: 'sbp-check-total',
  skipped: 'sbp-check-skipped',
  calc: 'sbp-check-calc',
};

/**
 * The outcome of the check of a sheet, under its fields and its errors: a line per fate of the rows — how many are
 * loaded, how many are not for a reason, how many are left out with no fault. The three numbers make the number of
 * the rows of the sheet, so a person sees at once what happens to every row. "Check again" is a quiet sign at the
 * end of the first line.
 */
@Component({
  selector: 'app-sbp-check-outcome',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [TranslatePipe, SMTButtonComponent, SMTTooltipDirective],
  templateUrl: './check-outcome.component.html',
  styleUrl: '../sbp.css',
})
export class SbpCheckOutcomeComponent {
  private readonly i18n = inject(I18nService);
  private readonly locale = inject(LOCALE_ID);

  readonly check = input.required<SbpCheckView>();
  /** When the rows were loaded; nothing — it is not known yet or they are not. */
  readonly loadedAt = input<string | null>(null);
  readonly disabled = input(false);
  /** A person asks for the check anew. */
  readonly recheck = output<void>();

  protected readonly pre = computed(() => this.check().status !== 'loaded');

  protected readonly lines = computed<OutLine[]>(() => {
    this.i18n.currentLang();
    const number = (value: number): string => this.number(value);
    const loadedAt = this.loadedAt();
    const at = loadedAt ? formatDate(loadedAt, 'dd.MM.yyyy HH:mm', this.locale) : '';
    return outcomeLines(this.check(), this.pre(), number, at).map((line) => ({
      kind: line.kind,
      id: line.id ?? line.kind,
      tone: line.tone,
      icon: line.kind === 'calc' ? 'functions' : ICONS[line.tone],
      lead: this.text(line.lead),
      parts: line.parts.map((part) => ({
        text: this.text(part.text),
        tip: part.tip ? this.text(part.tip) : '',
        testId: part.id ? `sbp-check-${part.id}` : null,
      })),
    }));
  });

  protected leadId(kind: SbpOutKind): string {
    return LEAD_IDS[kind];
  }

  /**
   * Writes a part. A text with `count` is taken in the form its number asks for, and the number is written as
   * numbers are read ("12 345"), which the dictionary alone would not do.
   */
  private text(part: SbpCheckText | string): string {
    if (typeof part === 'string') return part;
    const count = part.args?.['count'];
    if (typeof count !== 'number') return this.i18n.translate(part.key, part.args);
    const form = this.i18n.getPluralForm(count);
    return this.i18n.translate(`${part.key}.${form}`, { ...part.args, count: this.number(count) });
  }

  private number(value: number): string {
    return new Intl.NumberFormat(this.i18n.currentLang(), { maximumFractionDigits: 2 }).format(value);
  }
}
