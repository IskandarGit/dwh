import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { SMTAlertComponent } from '@shared/ui-kit/components/alert';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMTCheckboxComponent } from '@shared/ui-kit/components/forms/checkbox';
import { SMTControlComponent } from '@shared/ui-kit/components/forms/control';
import { SMTInputComponent } from '@shared/ui-kit/components/forms/input';
import { SMTMultiSelectComponent } from '@shared/ui-kit/components/forms/multi-select';
import { SMTSelectComponent, SMTSelectOption } from '@shared/ui-kit/components/forms/select';
import {
  SbpSelected,
  setAgg,
  setCodes,
  setDiv,
  setLabels,
  setMerged,
  setPeriodKind,
  setRange,
  setRatio,
  setRole,
  setSort,
} from './sbp-report-state';
import {
  SbpAgg,
  SbpItemView,
  SbpPeriodKind,
  SbpReportSpec,
  SbpSpecField,
  SbpSpecFilter,
  SbpSpecValue,
} from './sbp-reports.api';

const MEASURE_AGGS: readonly SbpAgg[] = ['sum', 'count', 'avg', 'max', 'min'];
const ID_AGGS: readonly SbpAgg[] = ['uniq', 'count'];
const UNITS: readonly number[] = [1, 1000, 1000000];
const KINDS: readonly SbpPeriodKind[] = ['month', 'quarter', 'year', 'ytd'];

/** What kind of setting the chosen chip has. */
type SetupKind = 'axis-level' | 'axis-period' | 'filter-level' | 'filter-period' | 'measure' | 'count' | 'ratio';

/**
 * The setting of the field a person chose on a shelf, under the shelves: the role of a cut, how its rows are
 * signed and ordered, the values a filter keeps, the step of the period, how a measure is counted and shown, the
 * formula of a ratio. Every change gives the layout back changed; the table is counted anew by the page.
 */
@Component({
  selector: 'app-sbp-report-item-setup',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    TranslatePipe,
    SMTAlertComponent,
    SMTButtonComponent,
    SMTCheckboxComponent,
    SMTControlComponent,
    SMTInputComponent,
    SMTMultiSelectComponent,
    SMTSelectComponent,
  ],
  templateUrl: './report-item-setup.component.html',
  styleUrls: ['../sbp.css', './sbp-reports.css'],
})
export class SbpReportItemSetupComponent {
  private readonly i18n = inject(I18nService);

  readonly spec = input.required<SbpReportSpec>();
  readonly selected = input.required<SbpSelected>();
  readonly view = input.required<SbpItemView>();
  /** The names of the values of the report, by their places: a ratio is made of two of them. */
  readonly valueNames = input<string[]>([]);

  readonly changed = output<SbpReportSpec>();
  readonly closed = output<void>();

  protected readonly item = computed(() => {
    const { shelf, i } = this.selected();
    return this.spec()[shelf][i] as SbpSpecField | SbpSpecValue | SbpSpecFilter | undefined;
  });

  protected readonly kind = computed<SetupKind | null>(() => {
    const item = this.item();
    if (!item) return null;
    const shelf = this.selected().shelf;
    if (shelf === 'values') return item.t === 'measure' ? 'measure' : item.t === 'ratio' ? 'ratio' : 'count';
    if (shelf === 'filters') return item.t === 'period' ? 'filter-period' : 'filter-level';
    return item.t === 'period' ? 'axis-period' : 'axis-level';
  });

  protected readonly dim = computed(() => (this.item() as SbpSpecField | undefined)?.dim ?? '');
  protected readonly level = computed(() => this.spec().levels[this.dim()] ?? {});
  protected readonly chosenLabels = computed(() => {
    const labels = this.level().labels;
    return labels && labels.length ? labels : ['name'];
  });

  protected readonly roleOptions = computed(() => options(this.view().roles));
  protected readonly codeOptions = computed(() => options(this.view().codes));
  protected readonly chosenCodes = computed(() => (this.item() as SbpSpecFilter | undefined)?.codes ?? []);

  protected readonly sortOptions = computed<SMTSelectOption<string>[]>(() => [
    { id: 'name', label: this.i18n.translate('sbp.reports.ui.sort.label') },
    { id: 'code', label: this.i18n.translate('sbp.reports.ui.sort.code') },
  ]);

  protected readonly kindOptions = computed<SMTSelectOption<SbpPeriodKind>[]>(() =>
    KINDS.map((id) => ({ id, label: this.i18n.translate(`sbp.reports.ui.step.${id}`) })),
  );

  protected readonly aggOptions = computed<SMTSelectOption<SbpAgg>[]>(() =>
    (this.view().id ? ID_AGGS : MEASURE_AGGS).map((id) => ({
      id,
      label: this.i18n.translate(`sbp.reports.agg.${id}`),
    })),
  );

  protected readonly unitOptions = computed<SMTSelectOption<number>[]>(() =>
    UNITS.map((id) => ({ id, label: this.i18n.translate(`sbp.reports.unit.x${id}`) })),
  );

  protected readonly countOptions = computed<SMTSelectOption<SbpAgg>[]>(() => [
    { id: 'uniq', label: this.i18n.translate('sbp.reports.ui.count.uniq') },
    { id: 'count', label: this.i18n.translate('sbp.reports.ui.count.rows') },
  ]);

  /** The values a ratio may be made of: every value that is not a ratio itself. */
  protected readonly partOptions = computed<SMTSelectOption<number>[]>(() => {
    const names = this.valueNames();
    return this.spec()
      .values.map((value, id) => ({ id, label: names[id] ?? '?', ratio: value.t === 'ratio' }))
      .filter((option) => !option.ratio)
      .map(({ id, label }) => ({ id, label }));
  });

  protected readonly value = computed(() => this.item() as SbpSpecValue | undefined);
  protected readonly filter = computed(() => this.item() as SbpSpecFilter | undefined);

  /** What happens to the files that have no column in the role of the cut. */
  protected noPathText(): string {
    const key = this.selected().shelf === 'filters' ? 'sbp.reports.ui.no_path.filter' : 'sbp.reports.ui.no_path.rows';
    return this.i18n.translate(key, { files: this.view().noPath.join('; ') });
  }

  protected onRole(dim: string | null): void {
    if (!dim) return;
    const { shelf, i } = this.selected();
    this.changed.emit(setRole(this.spec(), shelf, i, dim));
  }

  protected onLabel(label: string, on: boolean): void {
    const chosen = this.chosenLabels();
    // The order of the signs is the order of the list, not the order they were ticked in.
    const next = this.view()
      .labels.map((option) => option.value)
      .filter((value) => (value === label ? on : chosen.includes(value)));
    this.changed.emit(setLabels(this.spec(), this.dim(), next));
  }

  protected onSort(sort: string | null): void {
    this.changed.emit(setSort(this.spec(), this.dim(), sort ?? 'name'));
  }

  protected onMerged(on: boolean): void {
    this.changed.emit(setMerged(this.spec(), this.dim(), on));
  }

  protected onCodes(codes: readonly string[]): void {
    this.changed.emit(setCodes(this.spec(), this.selected().i, [...codes]));
  }

  protected onRange(from: unknown, to: unknown): void {
    this.changed.emit(setRange(this.spec(), this.selected().i, text(from), text(to)));
  }

  protected onKind(kind: SbpPeriodKind | null): void {
    if (kind) this.changed.emit(setPeriodKind(this.spec(), kind));
  }

  protected onAgg(agg: SbpAgg | null): void {
    if (agg) this.changed.emit(setAgg(this.spec(), this.selected().i, agg));
  }

  protected onDiv(div: number | null): void {
    this.changed.emit(setDiv(this.spec(), this.selected().i, div ?? 1));
  }

  protected onRatio(change: { a?: number | null; b?: number | null; pct?: boolean }): void {
    this.changed.emit(setRatio(this.spec(), this.selected().i, change));
  }
}

function options(list: { value: string; text: string }[]): SMTSelectOption<string>[] {
  return list.map((option) => ({ id: option.value, label: option.text }));
}

function text(value: unknown): string {
  return value === null || value === undefined ? '' : String(value);
}
