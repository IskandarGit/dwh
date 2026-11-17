import { DestroyRef, Injectable, Signal, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ProblemDetail } from '@core/models/common.models';
import { I18nService } from '@core/services/i18n.service';
import { isStale, problemLines } from '../refs/sbp-ref-draft';
import {
  SbpFormat,
  SbpFormatState,
  SbpPaintProp,
  SbpScalar,
  SbpScope,
  SbpTarget,
  countOwn,
  dropProp,
  overFormat,
  ownOrNull,
  resetTarget,
  sameFormat,
  setProp,
  setScalar,
} from './sbp-report-format';
import { SbpFormatsView, SbpReportsApiService } from './sbp-reports.api';

/** A column dragged to another width: a column of labels by its place, or a value by its place. */
interface Resized {
  kind: 'label' | 'value';
  at: number;
  width: number;
}

/**
 * The format of the reports on the screen of reports: the formats to choose from, the one in force, what the
 * person changed in it and has not saved yet, what the report on the screen changes over it, and the part of the
 * report that is picked. A change of the format of the organization is kept by the server when the person chooses
 * a format from the list or saves one under a name; what a report changes is kept when the report is saved.
 */
@Injectable()
export class SbpReportFormatStore {
  private readonly api = inject(SbpReportsApiService);
  private readonly i18n = inject(I18nService);
  private readonly destroyRef = inject(DestroyRef);

  /** The formats to choose from; null — not read yet. */
  readonly formats = signal<SbpFormatsView | null>(null);
  /** The panel "format" is open: a click on the report picks a part of it. */
  readonly open = signal(false);
  readonly busy = signal(false);
  readonly message = signal('');
  readonly error = signal('');
  private readonly state = signal<SbpFormatState | null>(null);
  private readonly asked = signal<SbpScope>('org');
  /** The parts the last click may mean and the one of them that is chosen. */
  private readonly pickedParts = signal<{ list: SbpTarget[]; at: number } | null>(null);
  /** Tells whether the person may change what the report on the screen changes: the page gives it. */
  private readonly owner = signal<Signal<boolean>>(signal(false));

  readonly canOrg = computed(() => !!this.formats()?.canEdit);
  /** The person may change what the report on the screen changes over the format of the organization. */
  readonly canRep = computed(() => this.owner()());
  /** The standard format: the first of the formats of the program. */
  readonly standard = computed<SbpFormat | null>(() => this.formats()?.presets[0]?.format ?? null);
  /** The id of the format on the screen. */
  readonly lookId = computed(() => this.state()?.id ?? '');
  /** The format in force: the one of the organization with what the report changes over it; null — not read yet. */
  readonly inForce = computed<SbpFormat | null>(() => {
    const state = this.state();
    return state ? overFormat(state.org, state.rep) : null;
  });
  /** The format of the organization is changed and not saved yet. */
  readonly changed = computed(() => {
    const state = this.state();
    return !!state && !sameFormat(state.org, state.base);
  });
  /** How many things the report changes over the format of the organization. */
  readonly own = computed(() => countOwn(this.state()?.rep));
  /** Where a change goes: where the person asked, if they may; else where they may. */
  readonly scope = computed<SbpScope>(() => {
    const asked = this.asked();
    if (asked === 'org') return this.canOrg() || !this.canRep() ? 'org' : 'rep';
    return this.canRep() || !this.canOrg() ? 'rep' : 'org';
  });
  /** The person may change something of how the report looks. */
  readonly canFormat = computed(() => this.canOrg() || this.canRep());
  readonly targets = computed(() => this.pickedParts()?.list ?? []);
  readonly targetAt = computed(() => this.pickedParts()?.at ?? 0);
  readonly target = computed<SbpTarget | null>(() => this.targets()[this.targetAt()] ?? null);
  /** The layers the person may change. */
  private readonly layers = computed(() => ({ org: this.canOrg(), rep: this.canRep() }));
  /** What the report changes, held until the formats are read. */
  private pending: SbpFormat = {};

  constructor() {
    this.load();
  }

  /** The page tells who may change what its report changes: the owner of the report, as the report itself. */
  ownerIs(may: Signal<boolean>): void {
    this.owner.set(may);
  }

  /** Reads the formats and puts the one in force on the screen. */
  load(): void {
    this.api
      .formats()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (formats) => this.take(formats, this.state()?.rep ?? {}),
        error: (problem: ProblemDetail) => this.error.set(problemLines(problem).join('; ')),
      });
  }

  /** Another report is on the screen: what it changes over the format of the organization comes with it. */
  setReport(own: SbpFormat | null | undefined): void {
    const state = this.state();
    this.pickedParts.set(null);
    this.message.set('');
    if (state) this.state.set({ ...state, rep: own ?? {} });
    else this.pending = own ?? {};
  }

  /** What the report on the screen changes, to save with it; null — nothing. */
  ownToSave(): SbpFormat | null {
    return ownOrNull(this.state()?.rep);
  }

  toggle(): void {
    this.open.update((on) => !on);
    if (!this.open()) this.pickedParts.set(null);
  }

  pick(list: SbpTarget[]): void {
    this.pickedParts.set(list.length ? { list, at: 0 } : null);
    this.message.set('');
  }

  setTargetAt(at: number): void {
    const picked = this.pickedParts();
    if (picked) this.pickedParts.set({ ...picked, at });
  }

  setScope(scope: SbpScope): void {
    this.asked.set(scope);
  }

  setProp(prop: SbpPaintProp, value: string | number | boolean): void {
    const target = this.target();
    if (target) this.change((state) => setProp(state, this.scope(), target, prop, value, this.layers()));
  }

  dropProp(prop: SbpPaintProp): void {
    const target = this.target();
    if (target) this.change((state) => dropProp(state, target, prop, this.layers()));
  }

  resetPart(): void {
    const target = this.target();
    if (target) this.change((state) => resetTarget(state, target, this.layers()));
  }

  setScalar(key: SbpScalar, value: string | number | boolean): void {
    this.change((state) => setScalar(state, this.scope(), key, value, this.layers()));
  }

  /** A column dragged to another width; `keys` — what the format names the values of the report with. */
  resize(column: Resized, keys: readonly string[]): void {
    const target =
      column.kind === 'label'
        ? { type: 'labelcol' as const, key: String(column.at) }
        : { type: 'measure' as const, key: keys[column.at] ?? '' };
    if (!target.key) return;
    this.change((state) => setProp(state, this.scope(), target, 'width', column.width, this.layers()));
  }

  /** The report changes nothing over the format of the organization any more. */
  clearOwn(): void {
    this.change((state) => ({ ...state, rep: {} }));
  }

  /** Puts a format from the list in force for all the reports of the organization. */
  choose(id: string): void {
    const formats = this.formats();
    if (!formats || !this.canOrg()) return;
    this.send(this.api.chooseFormat(id, formats.revision), () => '');
  }

  /** Back to the standard format: it is put in force, and the report changes nothing over it. */
  backToStandard(): void {
    const formats = this.formats();
    const standard = formats?.presets[0];
    if (!formats || !standard || !this.canOrg()) return;
    this.pickedParts.set(null);
    if (this.canRep()) this.change((state) => ({ ...state, rep: {} }));
    if (formats.active === standard.id) {
      this.take(formats, this.state()?.rep ?? {});
      return;
    }
    this.send(this.api.chooseFormat(standard.id, formats.revision), () => '');
  }

  /** Saves the format of the organization as it is on the screen under a name; it is in force from then on. */
  save(name: string): void {
    const state = this.state();
    if (!state || !this.canOrg()) return;
    this.send(this.api.saveFormat(name, state.org), () =>
      this.i18n.translate('sbp.reports.format.org.saved', { name }),
    );
  }

  private send(request: ReturnType<SbpReportsApiService['formats']>, done: () => string): void {
    this.busy.set(true);
    this.error.set('');
    request.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (formats) => {
        this.busy.set(false);
        this.take(formats, this.state()?.rep ?? {});
        this.message.set(done());
      },
      error: (problem: ProblemDetail) => {
        this.busy.set(false);
        this.error.set(problemLines(problem).join('; '));
        // Somebody else chose another format meanwhile: the screen shows what is in force now.
        if (isStale(problem)) this.load();
      },
    });
  }

  /** Puts the format in force on the screen; what the person changed in it and has not saved goes away. */
  private take(formats: SbpFormatsView, own: SbpFormat): void {
    const all = [...formats.presets, ...formats.saved];
    const active = all.find((format) => format.id === formats.active) ?? formats.presets[0];
    this.formats.set(formats);
    if (!active) return;
    const rep = this.state() ? own : this.pending;
    this.state.set({ id: active.id, base: active.format, org: active.format, rep });
  }

  private change(by: (state: SbpFormatState) => SbpFormatState): void {
    const state = this.state();
    if (!state || !this.canFormat()) return;
    this.message.set('');
    this.state.set(by(state));
  }
}
