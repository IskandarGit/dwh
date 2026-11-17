import { ChangeDetectionStrategy, Component, computed, inject, input, output, signal } from '@angular/core';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { SMTAlertComponent } from '@shared/ui-kit/components/alert';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMTControlComponent } from '@shared/ui-kit/components/forms/control';
import { SMTInputComponent } from '@shared/ui-kit/components/forms/input';
import { SMTRadioGroupComponent, SMTRadioOption } from '@shared/ui-kit/components/forms/radio-group';
import { SMTSelectComponent, SMTSelectOption } from '@shared/ui-kit/components/forms/select';
import { SbpFormatColorComponent } from './format-color.component';
import { SbpFormatSliderComponent } from './format-slider.component';
import {
  SBP_FILLS,
  SBP_INKS,
  SbpFormat,
  SbpPaint,
  SbpPaintProp,
  SbpScalar,
  SbpScope,
  SbpTarget,
  paintOf,
  sectionOf,
} from './sbp-report-format';

/** One thing of the picked part set to a value. */
export interface SbpPropSet {
  prop: SbpPaintProp;
  value: string | number | boolean;
}

/** A setting of the whole table set to a value. */
export interface SbpScalarSet {
  key: SbpScalar;
  value: string | number | boolean;
}

/** The longest name a format is saved under. */
const NAME_MAX = 40;

/** The limits of the sliders: the size of the letters, the height of a row, the width of a column. */
const LIMITS = { size: [11, 20], rowH: [22, 52], width: [50, 420] } as const;

/** Stands for "not set" in a list of decimals: the kit keeps a choice by its id. */
const UNSET = '';

/**
 * The panel "format", beside the report: where a change goes — to all the reports of the organization or to this
 * one alone; the part of the report a click picked, with its fill, the colour of its text, bold and italic, the
 * width of its column and its decimals; the settings of the whole table; and saving the format of the
 * organization under a name. Every change is told to the page, and the report is drawn anew at once.
 */
@Component({
  selector: 'app-sbp-report-format',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    TranslatePipe,
    SMTAlertComponent,
    SMTButtonComponent,
    SMTControlComponent,
    SMTInputComponent,
    SMTRadioGroupComponent,
    SMTSelectComponent,
    SbpFormatColorComponent,
    SbpFormatSliderComponent,
  ],
  templateUrl: './report-format.component.html',
  styleUrls: ['../sbp.css', './sbp-report-format.css'],
})
export class SbpReportFormatComponent {
  private readonly i18n = inject(I18nService);

  /** The format in force: the one of the organization with what the report changes over it. */
  readonly format = input.required<SbpFormat>();
  /** The parts the last click may mean, the nearest first; none — nothing is picked. */
  readonly targets = input<SbpTarget[]>([]);
  readonly targetAt = input(0);
  readonly scope = input<SbpScope>('org');
  /** The person may change the format of the organization. */
  readonly canOrg = input(false);
  /** The person may change what this report changes over it. */
  readonly canRep = input(false);
  /** How wide the column of the picked part is now; null — the part has no column of its own. */
  readonly width = input<number | null>(null);
  /** How many things this report changes over the format of the organization. */
  readonly own = input(0);
  /** The format of the organization is changed and not saved yet. */
  readonly changed = input(false);
  readonly saving = input(false);
  readonly message = input('');
  readonly error = input('');

  readonly scopeChange = output<SbpScope>();
  readonly targetChange = output<number>();
  readonly propSet = output<SbpPropSet>();
  readonly propDropped = output<SbpPaintProp>();
  readonly partReset = output<void>();
  readonly scalarSet = output<SbpScalarSet>();
  readonly ownCleared = output<void>();
  readonly saved = output<string>();
  readonly closed = output<void>();

  protected readonly name = signal('');
  protected readonly nameError = signal('');

  protected readonly target = computed<SbpTarget | null>(() => this.targets()[this.targetAt()] ?? null);
  /** What the format in force says of the picked part. */
  protected readonly paint = computed<SbpPaint>(() => {
    const target = this.target();
    return target ? paintOf(this.format(), sectionOf(target), target.key) : {};
  });
  /** The decimals set for the picked part, as the list keeps them. */
  protected readonly partDecimals = computed(() => {
    const decimals = this.paint().dec;
    return decimals === null || decimals === undefined ? UNSET : String(decimals);
  });

  protected readonly scopes = computed<SMTRadioOption<SbpScope>[]>(() => [
    {
      value: 'org',
      label: this.i18n.translate('sbp.reports.format.scope.org'),
      hint: this.i18n.translate(
        this.canOrg() ? 'sbp.reports.format.scope.org_hint' : 'sbp.reports.format.scope.org_denied',
      ),
      disabled: !this.canOrg(),
    },
    {
      value: 'rep',
      label: this.i18n.translate('sbp.reports.format.scope.rep'),
      hint: this.i18n.translate(
        this.canRep() ? 'sbp.reports.format.scope.rep_hint' : 'sbp.reports.format.scope.rep_denied',
      ),
      disabled: !this.canRep(),
    },
  ]);

  protected readonly parts = computed<SMTRadioOption<number>[]>(() =>
    this.targets().map((target, at) => ({
      value: at,
      label: this.i18n.translate(target.label.key, target.label.args),
    })),
  );

  protected readonly fonts = computed(() => [
    this.option('std', 'sbp.reports.format.font.std'),
    { id: 'calibri', label: 'Calibri' },
    { id: 'arial', label: 'Arial' },
    { id: 'times', label: 'Times New Roman' },
  ]);
  protected readonly grids = computed(() => [
    this.option('rows', 'sbp.reports.format.lines.rows'),
    this.option('full', 'sbp.reports.format.lines.full'),
  ]);
  protected readonly aligns = computed(() => [
    this.option('right', 'sbp.reports.format.align.right'),
    this.option('center', 'sbp.reports.format.align.center'),
  ]);
  protected readonly decimals = computed(() => [
    this.option('auto', 'sbp.reports.format.dec.auto'),
    ...['0', '1', '2'].map((id) => ({ id, label: id })),
    this.option('asis', 'sbp.reports.format.dec.asis'),
  ]);
  protected readonly repeats = computed(() => [
    this.option('0', 'sbp.reports.format.repeat.once'),
    this.option('1', 'sbp.reports.format.repeat.every'),
  ]);
  protected readonly longs = computed(() => [
    this.option('0', 'sbp.reports.format.long.cut'),
    this.option('1', 'sbp.reports.format.long.wrap'),
  ]);
  /** The decimals of the picked value or kind: by default — as its kind has them. */
  protected readonly partDecimalOptions = computed(() => [
    this.option(
      UNSET,
      this.target()?.type === 'kind' ? 'sbp.reports.format.dec.kind_default' : 'sbp.reports.format.dec.value_default',
    ),
    ...['0', '1', '2'].map((id) => ({ id, label: id })),
  ]);

  protected readonly fills = SBP_FILLS;
  protected readonly inks = SBP_INKS;
  protected readonly limits = LIMITS;
  protected readonly nameMax = NAME_MAX;

  protected onScope(scope: SbpScope | null): void {
    if (scope && scope !== this.scope()) this.scopeChange.emit(scope);
  }

  protected onTarget(at: number | null): void {
    if (at !== null && at !== this.targetAt()) this.targetChange.emit(at);
  }

  /** A fill: a colour, or — pressed on "none" — no fill here whatever the parts under say. */
  protected onFill(color: string): void {
    this.propSet.emit({ prop: 'fill', value: color });
  }

  /** A colour of the text: a colour, or — pressed on "none" — as the parts under say. */
  protected onColor(color: string): void {
    if (color) this.propSet.emit({ prop: 'color', value: color });
    else this.propDropped.emit('color');
  }

  protected toggle(prop: 'bold' | 'italic'): void {
    this.propSet.emit({ prop, value: !this.paint()[prop] });
  }

  protected onWidth(width: number): void {
    this.propSet.emit({ prop: 'width', value: width });
  }

  protected onPartDecimals(id: unknown): void {
    if (id === UNSET || id === null) this.propDropped.emit('dec');
    else this.propSet.emit({ prop: 'dec', value: Number(id) });
  }

  protected onScalar(key: SbpScalar, value: unknown): void {
    if (value !== null && value !== undefined) this.scalarSet.emit({ key, value: value as string | number });
  }

  /** A setting kept as on or off, chosen from a list of two. */
  protected onSwitch(key: SbpScalar, id: unknown): void {
    this.scalarSet.emit({ key, value: id === '1' });
  }

  protected setName(value: unknown): void {
    this.name.set(value === null || value === undefined ? '' : String(value));
    this.nameError.set('');
  }

  protected save(): void {
    const name = this.name().trim();
    if (!name) {
      this.nameError.set(this.i18n.translate('sbp.reports.format.org.name_required'));
      return;
    }
    this.saved.emit(name);
  }

  private option(id: string, key: string): SMTSelectOption<string> {
    return { id, label: this.i18n.translate(key) };
  }
}
