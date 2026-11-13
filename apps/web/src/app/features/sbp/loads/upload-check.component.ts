import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import { ProblemDetail } from '@core/models/common.models';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { PermissionService } from '@core/services/permission.service';
import { SMTAlertComponent } from '@shared/ui-kit/components/alert';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { problemLines } from '../refs/sbp-ref-draft';
import { SbpCheckView, SbpLoadsApiService, SbpPeriodOption } from '../sbp-loads.api';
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
  imports: [RouterLink, TranslatePipe, SMTAlertComponent, SMTButtonComponent],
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

  protected readonly view = signal<SbpCheckView | null>(null);
  protected readonly busy = signal(false);
  protected readonly errors = signal<string[]>([]);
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
    this.run(this.api.loadRows(this.loadId(), this.lang()), (view) => {
      this.justLoaded.set(true);
      this.done.emit(view);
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

  protected onPeriod(event: Event): void {
    const source = (event.target as HTMLSelectElement).value;
    if (this.busy() || !source) return;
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
        },
      });
  }

  private summaryOf(view: SbpCheckView): string {
    const pre = view.status !== 'loaded';
    const parts = [
      this.i18n.translate(pre ? 'sbp.check.summary.pre' : 'sbp.check.summary.post', {
        read: view.read,
        loaded: view.loaded,
      }),
    ];
    if (view.rejectedCount) {
      parts[0] +=
        ', ' +
        this.i18n.translate(pre ? 'sbp.check.summary.rejected_pre' : 'sbp.check.summary.rejected_post', {
          n: view.rejectedCount,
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
        this.ready.emit(false);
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
