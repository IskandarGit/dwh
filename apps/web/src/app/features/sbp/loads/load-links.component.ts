import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { ProblemDetail } from '@core/models/common.models';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { PermissionService } from '@core/services/permission.service';
import { SMTAlertComponent } from '@shared/ui-kit/components/alert';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMTDrawerRef, SMTDrawerService } from '@shared/ui-kit/components/drawer';
import { SMTCheckboxComponent } from '@shared/ui-kit/components/forms/checkbox';
import { SMTInputComponent } from '@shared/ui-kit/components/forms/input';
import { UiPageHeaderComponent } from '@shared/ui/ui-page-header.component';
import { isStale, problemLines } from '../refs/sbp-ref-draft';
import { SbpFieldNameCardComponent, SbpFieldNameCardData } from './field-name-card.component';
import { SbpLinkBook, SbpLinkColumnEdit, SbpLinkText, SbpLinksView, SbpLoadsApiService } from '../sbp-loads.api';
import {
  SbpLinkDraft,
  draftsChanged,
  draftsOf,
  draftsReady,
  editsOf,
  leadsOn,
  linksAfter,
  marked,
  nameAt,
  nameMissing,
  wayKey,
  withMark,
  withName,
} from './sbp-links';

/** A link column of a book as the page draws it under a column of the file: the way to it and where it leads. */
interface LinkRow {
  hops: string[];
  name: string;
  target: SbpLinkBook | null;
}

/**
 * "Links to the reference books", a page of a loaded file. Every column of the file that points at a book is drawn
 * with its book and the links of that book: a person writes the name of the field the column is, marks the links
 * that lead further on and names what each marked way ends with. A marked link opens the links of the next book by
 * "further"; a step that only leads on needs no name, the last marked step of a way does. Below stand the fields
 * of reports the file has. What is kept here is taken by every loaded file of the same form.
 */
@Component({
  selector: 'app-sbp-load-links',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    NgTemplateOutlet,
    RouterLink,
    TranslatePipe,
    SMTAlertComponent,
    SMTButtonComponent,
    SMTCheckboxComponent,
    SMTInputComponent,
    UiPageHeaderComponent,
  ],
  templateUrl: './load-links.component.html',
  styleUrl: '../sbp.css',
})
export class SbpLoadLinksComponent {
  private readonly api = inject(SbpLoadsApiService);
  private readonly i18n = inject(I18nService);
  private readonly permissions = inject(PermissionService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly drawer = inject(SMTDrawerService);

  protected readonly view = signal<SbpLinksView | null>(null);
  protected readonly drafts = signal<SbpLinkDraft[]>([]);
  protected readonly busy = signal(false);
  protected readonly errors = signal<string[]>([]);
  protected readonly saved = signal(false);
  /** The marked links whose next book is shown, by the letters of the column and the way. */
  protected readonly opened = signal<ReadonlySet<string>>(new Set());
  /** A person pressed "save" while a way had no name: the lines without one are shown as errors. */
  protected readonly checked = signal(false);
  /** The text columns a person marked or unmarked since the links were read, by their letters. */
  protected readonly textMarks = signal<Readonly<Record<string, boolean>>>({});

  protected readonly canEdit = computed(() => this.permissions.hasPermission('sbp.loads', 'edit'));
  protected readonly changed = computed(() => {
    const view = this.view();
    return !!view && (draftsChanged(view, this.drafts()) || Object.keys(this.textMarks()).length > 0);
  });
  protected readonly ready = computed(() => draftsReady(this.drafts()));

  private loadId = 0;
  private panel: SMTDrawerRef | null = null;

  constructor() {
    inject(ActivatedRoute)
      .paramMap.pipe(takeUntilDestroyed())
      .subscribe((params) => {
        this.loadId = Number(params.get('id'));
        this.read();
      });
    this.destroyRef.onDestroy(() => this.panel?.close());
  }

  /**
   * The links of the book a way ends at: what a person may mark next. A link of a book to itself that the way has
   * walked is not offered again.
   */
  protected linkRows(draft: SbpLinkDraft, hops: readonly string[]): LinkRow[] {
    const books = this.view()?.books ?? [];
    return linksAfter(books, draft.bookId, hops).map((link) => ({
      hops: [...hops, link.key],
      name: link.name,
      target: books.find((one) => one.id === link.target) ?? null,
    }));
  }

  protected bookName(draft: SbpLinkDraft): string {
    return this.view()?.books.find((book) => book.id === draft.bookId)?.name ?? '';
  }

  /** The name the field has when a person writes none: the name of the book. */
  protected defaultName(draft: SbpLinkDraft): string {
    return this.view()?.books.find((book) => book.id === draft.bookId)?.fieldName ?? '';
  }

  /** The names already given to fields of a book, for the tip under a line. */
  protected given(book: SbpLinkBook | null): string {
    return (book?.names ?? []).join(', ');
  }

  protected isMarked(draft: SbpLinkDraft, row: LinkRow): boolean {
    return marked(draft, row.hops);
  }

  protected name(draft: SbpLinkDraft, row: LinkRow): string {
    return nameAt(draft, row.hops);
  }

  protected missing(draft: SbpLinkDraft, row: LinkRow): boolean {
    return this.checked() && nameMissing(draft, row.hops);
  }

  protected isOpen(draft: SbpLinkDraft, row: LinkRow): boolean {
    return marked(draft, row.hops) && (this.opened().has(this.openKey(draft, row)) || leadsOn(draft, row.hops));
  }

  /** "Further" stands at a marked link whose next book has links a person may still mark and is not shown yet. */
  protected canOpen(draft: SbpLinkDraft, row: LinkRow): boolean {
    return (
      marked(draft, row.hops) &&
      !this.isOpen(draft, row) &&
      linksAfter(this.view()?.books ?? [], draft.bookId, row.hops).length > 0
    );
  }

  protected open(draft: SbpLinkDraft, row: LinkRow): void {
    this.opened.update((opened) => new Set([...opened, this.openKey(draft, row)]));
  }

  /** Whether a text column is a field of reports as the page stands now. */
  protected inReports(text: SbpLinkText): boolean {
    return this.textMarks()[text.letters] ?? text.inReports;
  }

  protected onText(text: SbpLinkText, on: boolean): void {
    this.saved.set(false);
    this.textMarks.update((marks) => {
      const next = { ...marks };
      if (on === text.inReports) delete next[text.letters];
      else next[text.letters] = on;
      return next;
    });
  }

  /**
   * Opens the panel of a column with its name alone. The name is kept in the page as the other changes are, and
   * "save" of the page sends it with them.
   */
  protected editName(draft: SbpLinkDraft): void {
    this.panel?.close();
    const letters = draft.letters;
    const current = computed(() => this.drafts().find((one) => one.letters === letters)?.field ?? '');
    const book = this.view()?.books.find((one) => one.id === draft.bookId) ?? null;
    const data: SbpFieldNameCardData = {
      letters,
      fileName: draft.name,
      book: book?.name ?? '',
      name: computed(() => current() || this.defaultName(draft)),
      byDefault: this.defaultName(draft),
      given: (book?.names ?? []).filter((name) => name !== book?.fieldName),
      busy: this.busy,
      change: (field) => {
        const now = this.drafts().find((one) => one.letters === letters);
        if (now) this.replace({ ...now, field });
      },
    };
    this.panel = this.drawer.open(SbpFieldNameCardComponent, {
      title: this.i18n.translate('sbp.cols.setup.title'),
      width: '440px',
      closeOnBackdropClick: true,
      data,
    });
  }

  protected onMark(draft: SbpLinkDraft, row: LinkRow, on: boolean): void {
    if (!on) {
      const prefix = this.openKey(draft, row);
      this.opened.update((opened) => new Set([...opened].filter((key) => !key.startsWith(prefix))));
    }
    this.replace(withMark(draft, row.hops, on));
  }

  protected onName(draft: SbpLinkDraft, row: LinkRow, event: Event): void {
    this.replace(withName(draft, row.hops, (event.target as HTMLInputElement).value));
  }

  protected save(): void {
    this.checked.set(true);
    this.saved.set(false);
    if (!this.ready()) {
      this.errors.set([this.i18n.translate('sbp.links.name_required')]);
      return;
    }
    this.busy.set(true);
    this.errors.set([]);
    this.api
      .setLinks(this.loadId, [...editsOf(this.drafts()), ...this.textEdits()])
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (view) => {
          this.busy.set(false);
          this.show(view);
          this.saved.set(true);
        },
        error: (problem: ProblemDetail) => {
          this.busy.set(false);
          this.errors.set(problemLines(problem));
          if (isStale(problem)) this.read(true);
        },
      });
  }

  private read(keepErrors = false): void {
    this.busy.set(true);
    if (!keepErrors) this.errors.set([]);
    this.api
      .links(this.loadId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (view) => {
          this.busy.set(false);
          this.show(view);
        },
        error: (problem: ProblemDetail) => {
          this.busy.set(false);
          this.view.set(null);
          this.errors.set(problemLines(problem));
        },
      });
  }

  private show(view: SbpLinksView): void {
    this.view.set(view);
    this.drafts.set(draftsOf(view));
    this.textMarks.set({});
    this.checked.set(false);
  }

  private textEdits(): SbpLinkColumnEdit[] {
    return Object.entries(this.textMarks()).map(([letters, inReports]) => ({ letters, inReports }));
  }

  private replace(next: SbpLinkDraft): void {
    this.saved.set(false);
    this.drafts.update((drafts) => drafts.map((draft) => (draft.letters === next.letters ? next : draft)));
  }

  private openKey(draft: SbpLinkDraft, row: LinkRow): string {
    return `${draft.letters}|${wayKey(row.hops)}`;
  }
}
