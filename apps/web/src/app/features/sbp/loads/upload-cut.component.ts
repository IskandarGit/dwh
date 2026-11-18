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
import { Observable } from 'rxjs';
import { ProblemDetail } from '@core/models/common.models';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { SMTControlComponent } from '@shared/ui-kit/components/forms/control';
import { SMTSelectComponent, SMTSelectOption } from '@shared/ui-kit/components/forms/select';
import { SbpColumnsView, SbpCut, SbpLoadsApiService } from '../sbp-loads.api';

/**
 * "The cut of the sheet" on the step "where the header and the data are". A sheet may repeat the same totals in
 * several cuts (by district, then by bank); one of them is loaded, and a person says which. The cuts come with the
 * columns of the sheet, so the field reads them once the header is set and again when the header is moved; a sheet
 * with no cuts shows no field.
 */
@Component({
  selector: 'app-sbp-upload-cut',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [TranslatePipe, SMTControlComponent, SMTSelectComponent],
  template: `
    @if (cuts().length) {
      <smt-control class="sbp-cut" [smtLabel]="'sbp.upload.cut' | t">
        <div class="sbp-measure__field">
          @for (turn of [redraw()]; track turn) {
            <smt-select
              class="sbp-measure__select"
              smtTriggerId="sbp-upload-cut-field"
              data-testid="sbp-upload-cut"
              [disabled]="busy() || disabled()"
              [options]="options()"
              [allowClear]="false"
              [value]="view()?.cut ?? null"
              (valueChange)="onCut($event)"
            ></smt-select>
          }
          <span
            class="material-symbols-outlined sbp-hint-icon"
            role="img"
            data-testid="sbp-upload-cut-hint"
            [attr.aria-label]="'sbp.upload.cut_hint' | t: { n: cuts().length }"
            [attr.title]="'sbp.upload.cut_hint' | t: { n: cuts().length }"
            >info</span
          >
        </div>
      </smt-control>
    }
  `,
  styleUrl: '../sbp.css',
})
export class SbpUploadCutComponent {
  private readonly api = inject(SbpLoadsApiService);
  private readonly i18n = inject(I18nService);
  private readonly destroyRef = inject(DestroyRef);

  readonly loadId = input.required<number>();
  /** The place of the header as the load holds it: the cuts are read anew when it changes. */
  readonly place = input.required<string>();
  readonly disabled = input(false);
  /** The cut that is loaded; null — the sheet has no cuts. */
  readonly chosen = output<SbpCut | null>();
  /** A refusal of the server, in its words. */
  readonly failed = output<ProblemDetail>();
  /** The cuts are being read or changed: the wizard waits, so two answers about the load never cross. */
  readonly working = output<boolean>();

  protected readonly view = signal<SbpColumnsView | null>(null);
  protected readonly busy = signal(false);
  /** Moves on with every refused change: the select is drawn anew and shows what the load holds. */
  protected readonly redraw = signal(0);

  protected readonly cuts = computed(() => this.view()?.cuts ?? []);
  protected readonly options = computed<SMTSelectOption<number>[]>(() =>
    this.cuts().map((part, index) => ({
      id: index + 1,
      label:
        part.firstRow > 0
          ? this.i18n.translate('sbp.cols.cut', {
              n: index + 1,
              from: part.firstRow,
              to: part.lastRow,
              title: part.title.join(', '),
            })
          : this.i18n.translate('sbp.cols.cut_empty', { n: index + 1 }),
    })),
  );

  constructor() {
    effect(() => {
      const id = this.loadId();
      this.place();
      untracked(() => this.run(this.api.columns(id)));
    });
  }

  protected onCut(part: number | null): void {
    if (part === null || part === this.view()?.cut || this.busy()) return;
    this.run(this.api.changeColumns(this.loadId(), [], part));
  }

  private run(call: Observable<SbpColumnsView>): void {
    this.busy.set(true);
    this.working.emit(true);
    call.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (view) => {
        this.busy.set(false);
        this.working.emit(false);
        this.view.set(view);
        this.chosen.emit(view.cuts[view.cut - 1] ?? null);
      },
      error: (problem: ProblemDetail) => {
        this.busy.set(false);
        this.working.emit(false);
        this.redraw.update((turn) => turn + 1);
        this.failed.emit(problem);
      },
    });
  }
}
