import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  Signal,
  TemplateRef,
  computed,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { ProblemDetail } from '@core/models/common.models';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { PermissionService } from '@core/services/permission.service';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMTDropdownButtonComponent, SMTMenuItem } from '@shared/ui-kit/components/dropdown-button';
import { SMTTabBarComponent, SMTTabItem } from '@shared/ui-kit/components/tab-bar';
import { ColumnInfo, TableConfig } from '@shared/ui-kit/components/table/table.types';
import { SMTTooltipDirective } from '@shared/ui-kit/directives/tooltip/tooltip.directive';
import { UiLocalTableComponent } from '@shared/ui/ui-local-table.component';
import { saveFile } from '../reports/sbp-report-view';
import { SbpCheckView, SbpLoadsApiService } from '../sbp-loads.api';
import { SbpCheckRejectedComponent } from './check-rejected.component';
import { SbpCheckLine, SbpCheckText, checkLines } from './sbp-check';

/**
 * The widths of the narrow columns, in percent: on a screen 1024 wide the header "rows" and the button "add to the
 * book" still stand in one line.
 */
const ROWS_WIDTH = 10;
const ACTION_WIDTH = 24;

/** The two tables of the errors: by what is wrong, and row by row. */
export type SbpCheckTab = 'why' | 'rows';

/**
 * How a column with errors is fixed: its panel is opened ("set up the column"), or — a link reports do not need —
 * the column becomes a text or is left out.
 */
export interface SbpCheckFix {
  letters: string;
  how: 'setup' | 'text' | 'skip';
}

/**
 * What a person has to fix before or after the rows of a sheet are loaded, between the fields of the check and its
 * outcome. Two tables under tabs: "what to fix" — a line per reason, with where it is in the file, in how many rows
 * and a button; "rows with errors" — the rows that are not loaded, one by one. The whole list as an Excel file is a
 * button at the end of the tabs. A sheet with no rows left out but with a total that differs shows one table with
 * no tabs, "what to check"; a clean sheet shows nothing.
 */
@Component({
  selector: 'app-sbp-check-errors',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    RouterLink,
    TranslatePipe,
    SMTButtonComponent,
    SMTDropdownButtonComponent,
    SMTTabBarComponent,
    SMTTooltipDirective,
    UiLocalTableComponent,
    SbpCheckRejectedComponent,
  ],
  templateUrl: './check-errors.component.html',
  styleUrl: '../sbp.css',
})
export class SbpCheckErrorsComponent {
  private readonly api = inject(SbpLoadsApiService);
  private readonly i18n = inject(I18nService);
  private readonly permissions = inject(PermissionService);
  private readonly destroyRef = inject(DestroyRef);

  readonly check = input.required<SbpCheckView>();
  readonly disabled = input(false);

  /** A person fixes a link reports do not need. */
  readonly fix = output<SbpCheckFix>();
  /** A person asks for every row, not the first ones only. */
  readonly showAll = output<void>();
  /** The list could not be handed over as a file. */
  readonly failed = output<ProblemDetail>();

  private readonly whatCell = viewChild.required<TemplateRef<unknown>>('whatCell');
  private readonly whereCell = viewChild.required<TemplateRef<unknown>>('whereCell');
  private readonly actionCell = viewChild.required<TemplateRef<unknown>>('actionCell');

  protected readonly tab = signal<SbpCheckTab>('why');
  protected readonly saving = signal(false);

  protected readonly pre = computed(() => this.check().status !== 'loaded');
  protected readonly canEdit = computed(() => this.permissions.hasPermission('sbp.loads', 'edit'));
  protected readonly canAdd = computed(() => this.permissions.hasPermission('sbp.refs', 'edit'));
  protected readonly lines = computed<SbpCheckLine[]>(() => {
    const lang = this.i18n.currentLang();
    const number = (value: number): string => new Intl.NumberFormat(lang, { maximumFractionDigits: 2 }).format(value);
    return checkLines(this.check(), this.pre(), number);
  });
  /** The table on the screen: the rows one by one only when there are such rows and a person asked for them. */
  protected readonly shown = computed<SbpCheckTab>(() => {
    if (!this.check().rejectedCount) return 'why';
    return this.lines().length ? this.tab() : 'rows';
  });
  protected readonly tabs = computed<SMTTabItem<SbpCheckTab>[]>(() => {
    this.i18n.currentLang();
    const rows: SMTTabItem<SbpCheckTab> = {
      value: 'rows',
      label: this.i18n.translate('sbp.check.tab.rows'),
      count: this.check().rejectedCount,
      panelId: 'sbp-check-panel',
    };
    // Rows are left out but no reason is listed: the tab of reasons would be empty, so it is not offered.
    if (!this.lines().length) return [rows];
    return [{ value: 'why', label: this.i18n.translate('sbp.check.tab.why'), panelId: 'sbp-check-panel' }, rows];
  });
  /** What "fix" offers for a link reports may not need. */
  protected readonly fixItems = computed<SMTMenuItem<SbpCheckFix['how']>[]>(() => {
    this.i18n.currentLang();
    return [
      { id: 'setup', label: this.i18n.translate('sbp.check.action.setup') },
      { id: 'text', label: this.i18n.translate('sbp.check.action.to_text') },
      { id: 'skip', label: this.i18n.translate('sbp.check.action.skip_column') },
    ];
  });

  /** What to fix, as the table of the kit shows it. */
  protected readonly config = computed<TableConfig<SbpCheckLine>>(() => {
    const lines = this.lines();
    // Rows are left out: the lines are errors. Otherwise only the total differs, and nothing is counted in rows.
    const errors = this.check().rejectedCount > 0;
    const counted = lines.some((line) => line.rows !== null);
    const acting = lines.some((line) => line.action !== null);
    const title = this.i18n.translate(errors ? 'sbp.check.tab.why' : 'sbp.check.to_check');
    // A difference of the total is a long line with numbers and has no buttons beside it: it gets half of the table.
    const whatWidth = errors ? 32 : 50;
    const columns = ['what', 'where'];
    if (counted) columns.push('rows');
    if (acting) columns.push('action');
    return {
      trackBy: (index) => index,
      ariaLabel: title,
      layout: 'fit',
      columns: {
        what: {
          ...this.column(errors ? 'sbp.check.th.error' : 'sbp.check.th.diff', this.whatCell),
          width: `${whatWidth}%`,
        },
        where: {
          ...this.column('sbp.check.th.where', this.whereCell),
          width: `${100 - whatWidth - (counted ? ROWS_WIDTH : 0) - (acting ? ACTION_WIDTH : 0)}%`,
        },
        rows: {
          header: { type: 'primitive', value: this.i18n.translate('sbp.check.th.rows') },
          content: { type: 'primitive', value: (line) => line.rows ?? '' },
          width: `${ROWS_WIDTH}%`,
          align: 'right',
        },
        action: {
          header: { type: 'primitive', value: '' },
          content: this.cell(this.actionCell),
          width: `${ACTION_WIDTH}%`,
        },
      },
      columnsOrder: columns,
    };
  });

  protected text(part: SbpCheckText): string {
    return this.i18n.translate(part.key, part.args);
  }

  protected what(line: SbpCheckLine): string {
    return line.what.map((part) => this.text(part)).join(' · ');
  }

  /** Where in the file: the column and, after it, the numbers of the rows. */
  protected where(line: SbpCheckLine): string {
    return [line.where, line.note ? this.text(line.note) : ''].filter(Boolean).join(' · ');
  }

  protected onTab(tab: SbpCheckTab | null): void {
    if (tab) this.tab.set(tab);
  }

  protected download(): void {
    const view = this.check();
    if (this.saving() || this.disabled()) return;
    this.saving.set(true);
    this.api
      .rejected(view.loadId, this.i18n.currentLang())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (file) => {
          this.saving.set(false);
          const name = view.fileName.replace(/\.xlsx$/i, '');
          saveFile(file, this.i18n.translate('sbp.check.xlsx.file', { file: name }) + '.xlsx');
        },
        error: (problem: ProblemDetail) => {
          this.saving.set(false);
          this.failed.emit(problem);
        },
      });
  }

  private cell(template: Signal<TemplateRef<unknown>>): ColumnInfo<SbpCheckLine>['content'] {
    return { type: 'templateRef', value: template };
  }

  private column(key: string, template: Signal<TemplateRef<unknown>>): ColumnInfo<SbpCheckLine> {
    return { header: { type: 'primitive', value: this.i18n.translate(key) }, content: this.cell(template) };
  }
}
