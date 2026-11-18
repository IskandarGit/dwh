import { DatePipe } from '@angular/common';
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
import { SMTSelectComponent, SMTSelectOption } from '@shared/ui-kit/components/forms/select';
import { SMTModalService } from '@shared/ui-kit/components/modal';
import { SMTTagComponent } from '@shared/ui-kit/components/tag';
import { isStale, problemLines } from '../refs/sbp-ref-draft';
import {
  SbpCardColumn,
  SbpKeyOption,
  SbpLoadCard,
  SbpLoadKey,
  SbpLoadsApiService,
  SbpOriginKind,
} from '../sbp-loads.api';
import { SbpMeasurePick, SbpMeasuresComponent } from './measures.component';
import { candidateRows, columnRole, originQuery, rowLabel, whereText } from './sbp-data';
import { measuresMatter } from './sbp-measures';

/**
 * The card of a loaded load, above its check: when it was loaded, where its header is, what its columns hold and
 * what the whole file belongs to. A file that has no column for a reference book, yet is all about one row of it,
 * is tied to that row here: the program does it by itself when exactly one row fits the name of the file, of the
 * sheet, the header or the cells above it; a person may choose another row or take the tie away. From the card the
 * load is replaced by a corrected file, continued by a file for a new period, or removed.
 */
@Component({
  selector: 'app-sbp-load-card',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    DatePipe,
    RouterLink,
    TranslatePipe,
    SMTAlertComponent,
    SMTButtonComponent,
    SMTSelectComponent,
    SMTTagComponent,
    SbpMeasuresComponent,
  ],
  templateUrl: './load-card.component.html',
  styleUrl: '../sbp.css',
})
export class SbpLoadCardComponent {
  private readonly api = inject(SbpLoadsApiService);
  private readonly i18n = inject(I18nService);
  private readonly permissions = inject(PermissionService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly modal = inject(SMTModalService);

  readonly loadId = input.required<number>();
  /** The load is removed. */
  readonly removed = output<void>();

  protected readonly card = signal<SbpLoadCard | null>(null);
  protected readonly busy = signal(false);
  protected readonly errors = signal<string[]>([]);
  /** The book a person is choosing a row of; null — none. */
  protected readonly pickedBook = signal<number | null>(null);
  protected readonly options = signal<SbpKeyOption[]>([]);

  protected readonly canEdit = computed(() => this.permissions.hasPermission('sbp.loads', 'edit'));
  /** The books a key can still be set in: those the load has no key in. */
  protected readonly freeBooks = computed(() => {
    const card = this.card();
    if (!card) return [];
    const taken = new Set(card.keys.map((key) => key.bookId));
    return card.books.filter((book) => !taken.has(book.id));
  });
  /** The measures are shown when a person has something to choose or to know of them. */
  protected readonly measuresShown = computed(() => {
    const card = this.card();
    return !!card && measuresMatter(card.measures, card.measureOptions);
  });
  protected readonly hints = computed(() => (this.card()?.hints ?? []).map((hint) => this.hintText(hint)));
  protected readonly bookOptions = computed<SMTSelectOption<number>[]>(() =>
    this.freeBooks().map((book) => ({ id: book.id, label: book.name })),
  );
  protected readonly rowOptions = computed<SMTSelectOption<string>[]>(() =>
    this.options().map((option) => ({ id: option.code, label: rowLabel(option.code, option.name) })),
  );

  constructor() {
    effect(() => {
      const id = this.loadId();
      untracked(() => {
        this.pickedBook.set(null);
        this.options.set([]);
        this.read(id);
      });
    });
  }

  protected keyLabel(key: SbpLoadKey): string {
    return this.i18n.translate('sbp.data.key', { book: key.bookName, row: rowLabel(key.code, key.name) });
  }

  /** Where the program found the key; empty — a person set it. */
  protected keyAuto(key: SbpLoadKey): string {
    const where = key.auto ?? [];
    return where.length ? this.i18n.translate('sbp.card.auto', { where: this.places(where) }) : '';
  }

  protected columnLine(column: SbpCardColumn): string {
    const role = columnRole(column);
    return this.i18n.translate('sbp.card.column', {
      letters: column.letters,
      name: column.name,
      role: this.i18n.translate(role.key, role.args),
    });
  }

  /** The address of the wizard that brings a file for this load. */
  protected bring(kind: SbpOriginKind): Record<string, number> {
    return originQuery(kind, this.loadId());
  }

  protected onBook(bookId: number | null): void {
    if (bookId === this.pickedBook()) return;
    this.options.set([]);
    if (bookId === null) {
      this.pickedBook.set(null);
      return;
    }
    this.pickedBook.set(bookId);
    this.busy.set(true);
    this.api
      .keyOptions(this.loadId(), bookId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (options) => {
          this.busy.set(false);
          // The answer of a book a person has already left is not shown.
          if (this.pickedBook() === bookId) this.options.set(options);
        },
        error: (problem: ProblemDetail) => this.fail(problem),
      });
  }

  protected onRow(code: string | null): void {
    const bookId = this.pickedBook();
    if (!code || bookId === null || this.busy()) return;
    this.run(this.api.setKey(this.loadId(), bookId, code), () => {
      this.pickedBook.set(null);
      this.options.set([]);
    });
  }

  protected clearKey(key: SbpLoadKey): void {
    if (!this.busy()) this.run(this.api.clearKey(this.loadId(), key.bookId));
  }

  protected setMeasure(pick: SbpMeasurePick): void {
    if (!this.busy()) this.run(this.api.setMeasure(this.loadId(), pick.letters, pick.measure));
  }

  /** Asks before removing the load; the confirmation of the kit. */
  protected askRemove(): void {
    const card = this.card();
    if (!card) return;
    this.modal
      .confirm({
        message: this.i18n.translate('sbp.data.delete_loaded_confirm', {
          name: card.fileName,
          sheet: card.sheet ?? '',
        }),
        yesLabel: this.i18n.translate('common.delete'),
        noLabel: this.i18n.translate('common.cancel'),
        destructive: true,
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((yes) => {
        if (yes) this.remove();
      });
  }

  private remove(): void {
    if (this.busy()) return;
    this.busy.set(true);
    this.api
      .delete(this.loadId())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.busy.set(false);
          this.removed.emit();
        },
        error: (problem: ProblemDetail) => this.fail(problem),
      });
  }

  /** Reads the card; a load that is not there is said by the check below, not twice. */
  private read(id: number): void {
    this.busy.set(true);
    this.errors.set([]);
    this.api
      .card(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (card) => {
          this.busy.set(false);
          this.card.set(card);
        },
        error: (problem: ProblemDetail) => {
          this.busy.set(false);
          this.card.set(null);
          if (problem.status !== 404) this.errors.set(problemLines(problem));
        },
      });
  }

  private hintText(hint: SbpLoadCard['hints'][number]): string {
    const first = hint.candidates[0];
    if (hint.candidates.length === 1 && first) {
      return this.i18n.translate('sbp.card.hint.single', {
        book: hint.bookName,
        row: rowLabel(first.code, first.name),
        where: this.places(first.where),
      });
    }
    return this.i18n.translate('sbp.card.hint.several', {
      book: hint.bookName,
      n: hint.candidates.length,
      rows: candidateRows(hint.candidates),
    });
  }

  private places(where: readonly string[]): string {
    return where
      .map((place) => whereText(place))
      .map((text) => this.i18n.translate(text.key, text.args))
      .join(', ');
  }

  /** Runs a call that answers the card; a refusal is shown in the words of the server and changes nothing. */
  private run(call: Observable<SbpLoadCard>, then?: () => void): void {
    this.busy.set(true);
    this.errors.set([]);
    call.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (card) => {
        this.busy.set(false);
        this.card.set(card);
        then?.();
      },
      error: (problem: ProblemDetail) => this.fail(problem),
    });
  }

  private fail(problem: ProblemDetail): void {
    this.busy.set(false);
    this.errors.set(problemLines(problem));
    if (isStale(problem)) this.readAnew();
  }

  /** The load was changed elsewhere: the card is read anew and the refusal stays in view. */
  private readAnew(): void {
    this.api
      .card(this.loadId())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (card) => {
          this.card.set(card);
          this.errors.set([this.i18n.translate('sbp.common.stale_refreshed')]);
        },
        error: (again: ProblemDetail) => this.errors.set(problemLines(again)),
      });
  }
}
