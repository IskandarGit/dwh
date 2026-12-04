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
import { Subject, catchError, of, switchMap, tap } from 'rxjs';
import { ProblemDetail } from '@core/models/common.models';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { SMTAlertComponent } from '@shared/ui-kit/components/alert';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMTControlComponent } from '@shared/ui-kit/components/forms/control';
import { SMTInputComponent } from '@shared/ui-kit/components/forms/input';
import { SMTSelectComponent, SMTSelectOption } from '@shared/ui-kit/components/forms/select';
import { SMTDialogComponent, SMTDialogContentDirective } from '@shared/ui-kit/components/modal';
import { UiFormActionsComponent } from '@shared/ui/ui-form-actions.component';
import {
  SbpMergeDirection,
  SbpMergePair,
  SbpMergePreview,
  SbpMergeResult,
  SbpMergeRow,
  SbpRefsApiService,
} from '../sbp-refs.api';
import { SbpRefsStore } from '../sbp-refs.store';
import { problemLines } from './sbp-ref-draft';

/** How many lines of a list the window shows; the count beside it tells them all. */
const LIST_LINES = 20;

/**
 * The window "merge reference books": two books that list the same things under different codes become one book
 * with two kinds of code. The program offers the pairs it found; a person takes one or chooses the two books, sees
 * what will happen — how many rows pair, which are carried over, which stop the merge, what points at the book
 * taken away — and confirms. Nothing is changed before "Merge".
 */
@Component({
  selector: 'app-sbp-ref-merge',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    TranslatePipe,
    SMTAlertComponent,
    SMTButtonComponent,
    SMTControlComponent,
    SMTInputComponent,
    SMTSelectComponent,
    SMTDialogComponent,
    SMTDialogContentDirective,
    UiFormActionsComponent,
  ],
  templateUrl: './ref-merge.component.html',
  styleUrl: '../sbp.css',
})
export class SbpRefMergeComponent {
  private readonly api = inject(SbpRefsApiService);
  private readonly store = inject(SbpRefsStore);
  private readonly i18n = inject(I18nService);
  private readonly destroyRef = inject(DestroyRef);

  readonly open = input(false);
  readonly closed = output<void>();
  /** The books were merged: what the merge did, with the book that stays. */
  readonly merged = output<SbpMergeResult>();

  protected readonly pairs = signal<SbpMergePair[] | null>(null);
  protected readonly keepId = signal<number | null>(null);
  protected readonly absorbId = signal<number | null>(null);
  protected readonly preview = signal<SbpMergePreview | null>(null);
  protected readonly kindName = signal('');
  protected readonly name = signal('');
  protected readonly loading = signal(false);
  protected readonly saving = signal(false);
  protected readonly errors = signal<string[]>([]);

  protected readonly bookOptions = computed<SMTSelectOption<number>[]>(() =>
    this.store.refs().map((book) => ({ id: book.id, label: book.name })),
  );
  protected readonly canMerge = computed(() => !!this.preview()?.possible && !this.loading());
  protected readonly addedColumns = computed(() => names(this.preview()?.columns.filter((c) => c.action === 'added')));
  protected readonly differingColumns = computed(() => this.preview()?.columns.filter((c) => c.diffs > 0) ?? []);
  protected readonly movedRoles = computed(() => names(this.preview()?.roles.filter((role) => !role.merged)));
  protected readonly mergedRoles = computed(() => names(this.preview()?.roles.filter((role) => role.merged)));

  protected readonly lines = LIST_LINES;

  private readonly asks = new Subject<{ keepId: number; absorbId: number }>();

  constructor() {
    this.asks
      .pipe(
        tap(() => {
          this.loading.set(true);
          this.errors.set([]);
        }),
        switchMap((pair) =>
          this.api.mergePreview(pair.keepId, pair.absorbId).pipe(
            catchError((problem: ProblemDetail) => {
              this.errors.set(problemLines(problem));
              return of(null);
            }),
          ),
        ),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe((preview) => {
        this.loading.set(false);
        this.preview.set(preview);
        if (preview) {
          this.kindName.set(preview.absorb.name);
          this.name.set(preview.keep.name);
        }
      });
    // Each opening starts anew: the pairs are asked again, nothing is chosen.
    effect(() => {
      if (!this.open()) return;
      untracked(() => this.start());
    });
  }

  /** What a merge of the pair brings when the recommended book stays, in words. */
  protected pairFacts(pair: SbpMergePair): string {
    const best: SbpMergeDirection = pair.recommendedKeepId === pair.a.id ? pair.keepA : pair.keepB;
    const keep = pair.recommendedKeepId === pair.a.id ? pair.a : pair.b;
    const absorb = pair.recommendedKeepId === pair.a.id ? pair.b : pair.a;
    return this.i18n.translate(pair.byNameOnly ? 'sbp.merge.pair_hint' : 'sbp.merge.pair_facts', {
      keep: keep.name,
      rows: absorb.rows,
      paired: best.paired,
      carried: best.carried,
      blocked: best.blocked,
    });
  }

  protected take(pair: SbpMergePair): void {
    const keep = pair.recommendedKeepId;
    this.choose(keep, keep === pair.a.id ? pair.b.id : pair.a.id);
  }

  protected setKeep(id: number | null): void {
    this.choose(id, this.absorbId());
  }

  protected setAbsorb(id: number | null): void {
    this.choose(this.keepId(), id);
  }

  protected swap(): void {
    this.choose(this.absorbId(), this.keepId());
  }

  protected setText(field: 'kindName' | 'name', event: Event): void {
    this[field].set((event.target as HTMLInputElement).value);
  }

  /** The first lines of a list of rows: "code — name", and the reason a row cannot be carried. */
  protected rowLines(rows: SbpMergeRow[]): string[] {
    return rows.slice(0, LIST_LINES).map((row) => {
      const line = row.name && row.name !== row.code ? `${row.code} — ${row.name}` : row.code;
      return row.why ? `${line}: ${this.i18n.translate(`sbp.merge.why.${row.why}`)}` : line;
    });
  }

  protected merge(): void {
    const preview = this.preview();
    if (!preview || !preview.possible || this.saving()) return;
    this.saving.set(true);
    this.errors.set([]);
    this.api
      .merge({
        keepId: preview.keep.id,
        absorbId: preview.absorb.id,
        keepVersion: preview.keep.lockVersion,
        absorbVersion: preview.absorb.lockVersion,
        kindName: this.kindName(),
        name: this.name(),
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (result) => {
          this.saving.set(false);
          this.merged.emit(result);
        },
        error: (problem: ProblemDetail) => {
          this.saving.set(false);
          this.errors.set(problemLines(problem));
        },
      });
  }

  private start(): void {
    this.pairs.set(null);
    this.keepId.set(null);
    this.absorbId.set(null);
    this.preview.set(null);
    this.errors.set([]);
    this.store.ensureLoaded();
    this.api
      .mergePairs()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (pairs) => this.pairs.set(pairs),
        error: (problem: ProblemDetail) => {
          this.pairs.set([]);
          this.errors.set(problemLines(problem));
        },
      });
  }

  /** Two different books chosen — the program is asked what their merge would do. */
  private choose(keepId: number | null, absorbId: number | null): void {
    this.keepId.set(keepId);
    this.absorbId.set(absorbId);
    this.preview.set(null);
    if (keepId !== null && absorbId !== null && keepId !== absorbId) {
      this.asks.next({ keepId, absorbId });
    }
  }
}

function names(items: { name: string }[] | undefined): string {
  return (items ?? []).map((item) => `«${item.name}»`).join(', ');
}
