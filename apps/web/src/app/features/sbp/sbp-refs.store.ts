import { Injectable, inject, signal } from '@angular/core';
import { ProblemDetail } from '@core/models/common.models';
import { SbpRefItem, SbpRefsApiService } from './sbp-refs.api';

/**
 * The reference books in use, shared by the side menu (its submenu lists them) and the screens. A screen that
 * creates, renames, archives or restores a book asks for a reload, so the menu follows.
 */
@Injectable({ providedIn: 'root' })
export class SbpRefsStore {
  private readonly api = inject(SbpRefsApiService);

  readonly refs = signal<SbpRefItem[]>([]);
  /** Whether the list has been read at least once: before that an empty list means "not known yet". */
  readonly loaded = signal(false);
  readonly error = signal<ProblemDetail | null>(null);

  private loading = false;

  /** Reads the list once; later calls do nothing until {@link reload}. */
  ensureLoaded(): void {
    if (!this.loaded() && !this.loading) {
      this.reload();
    }
  }

  reload(): void {
    this.loading = true;
    this.api.list().subscribe({
      next: (refs) => {
        this.refs.set(refs);
        this.loaded.set(true);
        this.error.set(null);
        this.loading = false;
      },
      error: (problem: ProblemDetail) => {
        this.error.set(problem);
        this.loading = false;
      },
    });
  }
}
