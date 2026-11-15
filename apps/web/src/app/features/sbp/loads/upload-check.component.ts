import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  Signal,
  TemplateRef,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import { ProblemDetail } from '@core/models/common.models';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { PermissionService } from '@core/services/permission.service';
import { SMTAlertComponent } from '@shared/ui-kit/components/alert';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMTControlComponent } from '@shared/ui-kit/components/forms/control';
import { SMTSelectComponent, SMTSelectOption } from '@shared/ui-kit/components/forms/select';
import { ColumnInfo, TableConfig } from '@shared/ui-kit/components/table/table.types';
import { UiKpiCardComponent } from '@shared/ui/ui-kpi-card.component';
import { UiLocalTableComponent } from '@shared/ui/ui-local-table.component';
import { isStale, problemLines } from '../refs/sbp-ref-draft';
import { SbpCheckView, SbpLoadsApiService, SbpPeriodOption, SbpRejectedRow } from '../sbp-loads.api';
import { SbpCheckLine, SbpCheckText, canLoad, checkLines, totalState } from './sbp-check';

/**
 * The step "check and loading" of the wizard that loads a data file, and the same check of a load whose rows are
 * loaded. The server says how many rows are read, how many are loaded and which are not, each with its reason; a
 * person adds the missing codes to the books, makes a column a text or leaves it out, picks where the period comes
 * from — and loads the rows. Nothing of the check is kept: it is asked anew after every change.
 */
@Component({
  selector: 'app-sbp-upload-check',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    RouterLink,
    TranslatePipe,
    SMTAlertComponent,
    SMTButtonComponent,
    SMTControlComponent,
    SMTSelectComponent,
    UiKpiCardComponent,
    UiLocalTableComponent,
  ],
  templateUrl: './upload-check.component.html',
  styleUrl: '../sbp.css',
})
export class SbpUploadCheckComponent {
  private readonly api = inject(SbpLoadsApiService);
  private readonly i18n = inject(I18nService);
  private readonly permissions = inject(PermissionService);
  private readonly destroyRef = inject(DestroyRef);

  readonly loadId = input.required<number>();

  /** Whether the rows can be loaded now. */
  readonly ready = output<boolean>();
  /** The rows are loaded. */
  readonly done = output<SbpCheckView>();

  private readonly lineColCell = viewChild.required<TemplateRef<unknown>>('lineColCell');
  private readonly lineWhatCell = viewChild.required<TemplateRef<unknown>>('lineWhatCell');
  private readonly lineActionCell = viewChild.required<TemplateRef<unknown>>('lineActionCell');
  private readonly rejectedRowCell = viewChild.required<TemplateRef<unknown>>('rejectedRowCell');
  private readonly rejectedKeysCell = viewChild.required<TemplateRef<unknown>>('rejectedKeysCell');
  private readonly rejectedWhyCell = viewChild.required<TemplateRef<unknown>>('rejectedWhyCell');

  protected readonly view = signal<SbpCheckView | null>(null);
  protected readonly busy = signal(false);
  protected readonly errors = signal<string[]>([]);
  /** Moves on with every refused change: the select of the period is drawn anew and shows what the load holds. */
  protected readonly redraw = signal(0);
  /** Every row that is not loaded is shown, not the first ones only. */
  protected readonly showAll = signal(false);
  /** The rows were loaded on this screen just now. */
  protected readonly justLoaded = signal(false);

  protected readonly pre = computed(() => this.view()?.status !== 'loaded');
  protected readonly canEdit = computed(() => this.permissions.hasPermission('sbp.loads', 'edit'));
  protected readonly canAdd = computed(() => this.permissions.hasPermission('sbp.refs', 'edit'));
  protected readonly total = computed(() => {
    const view = this.view();
    return view ? totalState(view) : 'none';
  });
  protected readonly lines = computed<SbpCheckLine[]>(() => {
    const view = this.view();
    return view ? checkLines(view, this.pre(), (value) => this.number(value)) : [];
  });
  protected readonly summary = computed(() => {
    const view = this.view();
    return view ? this.summaryOf(view) : '';
  });
  /** Where the period of the rows may come from. */
  protected readonly periodOptions = computed<SMTSelectOption<string>[]>(() => {
    this.i18n.currentLang();
    return (this.view()?.period.options ?? []).map((option) => ({
      id: option.source,
      label: this.periodText(option),
    }));
  });

  /** What is not loaded and why, as the table of the kit shows it. */
  protected readonly linesConfig = computed<TableConfig<SbpCheckLine>>(() => ({
    trackBy: (index) => index,
    ariaLabel: this.i18n.translate('sbp.check.not_loading.title'),
    layout: 'fit',
    columns: {
      column: { ...this.tableColumn<SbpCheckLine>('sbp.check.th.column', this.lineColCell), width: '18%' },
      what: { ...this.tableColumn<SbpCheckLine>('sbp.check.th.what', this.lineWhatCell), width: '42%' },
      rows: {
        header: { type: 'primitive', value: this.i18n.translate('sbp.check.th.rows') },
        content: { type: 'primitive', value: (line) => line.rows ?? '' },
        width: '10%',
        align: 'right',
      },
      action: { ...this.tableColumn<SbpCheckLine>('sbp.check.th.action', this.lineActionCell), width: '30%' },
    },
    columnsOrder: ['column', 'what', 'rows', 'action'],
  }));

  /** The rows that are not loaded, as the table of the kit shows them. */
  protected readonly rejectedConfig = computed<TableConfig<SbpRejectedRow>>(() => ({
    trackBy: (_index, row) => row.rowNo,
    ariaLabel: this.i18n.translate('sbp.check.rejected.th.why'),
    layout: 'fit',
    columns: {
      row: {
        ...this.tableColumn<SbpRejectedRow>('sbp.check.rejected.th.row', this.rejectedRowCell),
        width: '10%',
        align: 'right',
      },
      values: {
        ...this.tableColumn<SbpRejectedRow>('sbp.check.rejected.th.values', this.rejectedKeysCell),
        width: '30%',
      },
      why: { ...this.tableColumn<SbpRejectedRow>('sbp.check.rejected.th.why', this.rejectedWhyCell), width: '60%' },
    },
    columnsOrder: ['row', 'values', 'why'],
  }));
  protected readonly conflictLetters = computed(() =>
    (this.view()?.conflicts ?? []).map((conflict) => conflict.letters.join(', ')).join('; '),
  );

  constructor() {
    effect(() => {
      const id = this.loadId();
      untracked(() => {
        this.showAll.set(false);
        this.justLoaded.set(false);
        this.run(this.api.check(id, this.lang()));
      });
    });
  }

  /** Loads the rows; the wizard calls it from its foot. */
  loadRows(): void {
    if (this.busy() || !canLoad(this.view())) return;
    const id = this.loadId();
    const loaded = (view: SbpCheckView): void => {
      this.justLoaded.set(true);
      this.done.emit(view);
    };
    this.busy.set(true);
    this.errors.set([]);
    this.api
      .loadRows(id, this.lang())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (view) => {
          this.busy.set(false);
          this.view.set(view);
          this.ready.emit(canLoad(view));
          loaded(view);
        },
        error: (problem: ProblemDetail) => {
          this.busy.set(false);
          // The rows are in already: the answer to the first press was lost on the way. The person is shown
          // the outcome, not a refusal.
          if (problem.messageKey === 'error.sbp.load_already_loaded') {
            this.run(this.api.check(id, this.lang()), loaded);
            return;
          }
          this.errors.set(problemLines(problem));
          this.ready.emit(canLoad(this.view()));
          // Another person changed the columns after this check was read: the rows are not loaded by what the
          // person did not see — the check is read anew.
          if (isStale(problem)) this.readAnew();
        },
      });
  }

  protected recheck(): void {
    if (!this.busy()) this.run(this.api.check(this.loadId(), this.lang(), this.showAll()));
  }

  protected text(part: SbpCheckText): string {
    return this.i18n.translate(part.key, part.args);
  }

  protected what(line: SbpCheckLine): string {
    return line.what.map((part) => this.text(part)).join(' · ');
  }

  protected periodText(option: SbpPeriodOption): string {
    if (option.source === 'header' || option.source === 'load') {
      return this.i18n.translate(`sbp.check.period.${option.source}`);
    }
    return this.i18n.translate('sbp.check.period.column', { letters: option.source, name: option.name ?? '' });
  }

  protected onPeriod(source: string | null): void {
    if (this.busy() || !source || source === this.view()?.period.selected) return;
    this.showAll.set(false);
    this.run(this.api.setPeriod(this.loadId(), source, this.lang()));
  }

  /** A link reports do not need: the column becomes a text, and its rows are loaded. */
  protected toText(letters: string): void {
    this.changeColumn({ letters, role: 'text' });
  }

  protected skipColumn(letters: string): void {
    this.changeColumn({ letters, hidden: true });
  }

  protected allRejected(): void {
    if (this.busy()) return;
    this.showAll.set(true);
    this.run(this.api.check(this.loadId(), this.lang(), true));
  }

  protected download(): void {
    const view = this.view();
    if (!view || this.busy()) return;
    this.busy.set(true);
    this.errors.set([]);
    this.api
      .rejected(view.loadId, this.lang())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (file) => {
          this.busy.set(false);
          const name = view.fileName.replace(/\.xlsx$/i, '');
          save(file, this.i18n.translate('sbp.check.xlsx.file', { file: name }) + '.xlsx');
        },
        error: (problem: ProblemDetail) => {
          this.busy.set(false);
          this.errors.set(problemLines(problem));
        },
      });
  }

  protected keysText(keys: { letters: string; value: string | null }[]): string {
    return keys.map((key) => `${key.letters}: ${key.value ?? '—'}`).join(' · ');
  }

  private tableColumn<T>(key: string, template: Signal<TemplateRef<unknown>>): ColumnInfo<T> {
    return {
      header: { type: 'primitive', value: this.i18n.translate(key) },
      content: { type: 'templateRef', value: template },
    };
  }

  private changeColumn(change: { letters: string; role?: string; hidden?: boolean }): void {
    if (this.busy()) return;
    const id = this.loadId();
    this.busy.set(true);
    this.errors.set([]);
    this.api
      .changeColumns(id, [change])
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.busy.set(false);
          this.showAll.set(false);
          this.run(this.api.check(id, this.lang()));
        },
        error: (problem: ProblemDetail) => {
          this.busy.set(false);
          this.errors.set(problemLines(problem));
          if (isStale(problem)) this.readAnew();
        },
      });
  }

  /** The load was changed elsewhere: the check is read anew and the refusal stays in view. */
  private readAnew(): void {
    this.api
      .check(this.loadId(), this.lang())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (view) => {
          this.view.set(view);
          this.ready.emit(canLoad(view));
          this.errors.set([this.i18n.translate('sbp.common.stale_refreshed')]);
        },
        error: (again: ProblemDetail) => this.errors.set(problemLines(again)),
      });
  }

  private summaryOf(view: SbpCheckView): string {
    const pre = view.status !== 'loaded';
    const parts = [
      this.i18n.translate(pre ? 'sbp.check.summary.pre' : 'sbp.check.summary.post', {
        read: this.number(view.read),
        loaded: this.number(view.loaded),
      }),
    ];
    if (view.rejectedCount) {
      parts[0] +=
        ', ' +
        this.i18n.translate(pre ? 'sbp.check.summary.rejected_pre' : 'sbp.check.summary.rejected_post', {
          n: this.number(view.rejectedCount),
        });
    }
    const period = view.period.options.find((option) => option.source === view.period.selected);
    if (period) parts.push(this.i18n.translate('sbp.check.summary.period', { period: this.periodText(period) }));
    if (totalState(view) === 'ok') {
      let total = this.i18n.translate('sbp.check.summary.total_ok', { total: view.totalCheck?.cols.length ?? 0 });
      if (view.rejectedCount) total += ` (${this.i18n.translate('sbp.check.summary.total_with_rejected')})`;
      parts.push(total);
    }
    return parts.join(' · ');
  }

  private number(value: number): string {
    return new Intl.NumberFormat(this.lang(), { maximumFractionDigits: 2 }).format(value);
  }

  private lang(): string {
    return this.i18n.currentLang();
  }

  /** Runs a call that answers the check; a refusal is shown in the words of the server and changes nothing. */
  private run(call: Observable<SbpCheckView>, then?: (view: SbpCheckView) => void): void {
    this.busy.set(true);
    this.errors.set([]);
    call.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (view) => {
        this.busy.set(false);
        this.view.set(view);
        this.ready.emit(canLoad(view));
        then?.(view);
      },
      error: (problem: ProblemDetail) => {
        this.busy.set(false);
        this.errors.set(problemLines(problem));
        this.redraw.update((turn) => turn + 1);
        // What is on the screen stays as it was: rows that could be loaded before the refusal still can.
        this.ready.emit(canLoad(this.view()));
        if (isStale(problem)) this.readAnew();
      },
    });
  }
}

/** Hands a file to the browser to save under the name given. */
function save(file: Blob, name: string): void {
  const url = URL.createObjectURL(file);
  try {
    const anchor = document.createElement('a');
    anchor.href = url;
    anchor.download = name;
    anchor.click();
  } finally {
    URL.revokeObjectURL(url);
  }
}
