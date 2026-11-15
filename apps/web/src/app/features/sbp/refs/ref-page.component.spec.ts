import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { SMTModalService } from '@shared/ui-kit/components/modal';
import { SbpRef, SbpRefsApiService, SbpRow } from '../sbp-refs.api';
import { aRef, allByTestId, byTestId, permissions, settle, textOf } from '../sbp-testing';
import { SbpRefPageComponent } from './ref-page.component';

const rows = [
  { id: 11, revision: 3, code: '01', name: 'TEST банк 1', vals: {} },
  { id: 12, revision: 0, code: '02', name: 'TEST банк 2', vals: {} },
] as unknown as SbpRow[];

async function render(options: { allowed?: boolean; ref?: SbpRef; query?: Record<string, string> } = {}) {
  const ref = options.ref ?? aRef();
  const api = {
    list: vi.fn(() => of([])),
    get: vi.fn(() => of(ref)),
    rows: vi.fn(() => of({ items: rows, hasMore: false, nextCursor: null, totalEstimated: 2 })),
    updateRow: vi.fn(() => of(rows[0])),
    deleteRow: vi.fn(() => of(undefined)),
    archive: vi.fn(() => of(undefined)),
  };
  const modal = { confirm: vi.fn(() => of(true)) };
  TestBed.configureTestingModule({
    imports: [SbpRefPageComponent],
    providers: [
      provideRouter([]),
      permissions(options.allowed !== false),
      { provide: SbpRefsApiService, useValue: api },
      { provide: SMTModalService, useValue: modal },
      {
        provide: ActivatedRoute,
        useValue: {
          paramMap: of(convertToParamMap({ id: '1' })),
          snapshot: { queryParamMap: convertToParamMap(options.query ?? {}) },
        },
      },
    ],
  });
  const fixture = TestBed.createComponent(SbpRefPageComponent);
  await settle(fixture);
  return { fixture, api, modal };
}

describe('SbpRefPageComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('shows the book under the page header and its rows in the table standard', async () => {
    const { fixture } = await render();
    const root = fixture.nativeElement as HTMLElement;

    expect(textOf(root.querySelector('ui-page-header h1'))).toBe('Bank');
    expect(byTestId(fixture, 'sbp-rows')?.tagName).toBe('UI-LOCAL-TABLE');
    expect(allByTestId(fixture, 'sbp-row-code').map((cell) => textOf(cell))).toEqual(['01', '02']);
    expect(byTestId(fixture, 'sbp-rows-search')?.closest('smt-input')).not.toBeNull();
    expect(root.querySelectorAll('.sbp-page > section input:not(.smt-input__field):not([type="file"])').length).toBe(0);
  });

  it('edits a row in fields of the kit and saves it', async () => {
    const { fixture, api } = await render();

    allByTestId(fixture, 'sbp-row')[0].click();
    fixture.detectChanges();
    const name = byTestId(fixture, 'sbp-row-name-input') as HTMLInputElement;
    expect(name.closest('smt-input')).not.toBeNull();
    name.value = 'TEST банк первый';
    name.dispatchEvent(new Event('input', { bubbles: true }));
    byTestId(fixture, 'sbp-row-save')?.click();
    await settle(fixture);

    expect(api.updateRow).toHaveBeenCalledWith(1, 11, { code: '01', name: 'TEST банк первый', vals: {} }, 3);
    expect(byTestId(fixture, 'sbp-ref-notice')?.tagName).toBe('SMT-ALERT');
  });

  it('asks with the confirmation of the kit before a row is removed', async () => {
    const { fixture, api, modal } = await render();

    allByTestId(fixture, 'sbp-row')[1].click();
    fixture.detectChanges();
    byTestId(fixture, 'sbp-row-delete')?.click();
    await settle(fixture);

    expect(modal.confirm).toHaveBeenCalledWith(expect.objectContaining({ destructive: true, yesLabel: 'Удалить' }));
    expect(api.deleteRow).toHaveBeenCalledWith(1, 12);
  });

  it('opens a new row with the code a load is missing and shows the way back to that load', async () => {
    const { fixture } = await render({ query: { addRow: '1', code: '62', fromLoad: '7' } });

    expect((byTestId(fixture, 'sbp-row-code-input') as HTMLInputElement).value).toBe('62');
    const back = byTestId(fixture, 'sbp-ref-back-to-load');
    expect(back?.classList.contains('smt-button')).toBe(true);
    expect(back?.getAttribute('href')).toBe('/sbp/data/upload/7?step=check');
  });

  it('only shows the rows to a person who may not change the book', async () => {
    const { fixture } = await render({ allowed: false });

    expect(byTestId(fixture, 'sbp-row-add')).toBeNull();
    expect(byTestId(fixture, 'sbp-import-open')).toBeNull();
    expect(byTestId(fixture, 'sbp-ref-archive')).toBeNull();
    allByTestId(fixture, 'sbp-row')[0].click();
    fixture.detectChanges();
    expect(byTestId(fixture, 'sbp-row-edit')).toBeNull();
  });

  it('marks an archived book with a badge of the kit beside its name', async () => {
    const { fixture } = await render({ ref: aRef({ archived: true }) });

    expect(byTestId(fixture, 'sbp-ref-archived')?.tagName).toBe('SMT-BADGE');
  });

  it('closes the form and reads the rows anew when the row was changed elsewhere', async () => {
    const { fixture, api } = await render();
    api.updateRow.mockReturnValueOnce(
      throwError(() => ({ title: 'x', status: 409, code: 'revision_conflict', detail: 'changed elsewhere' })),
    );
    const read = api.rows.mock.calls.length;

    allByTestId(fixture, 'sbp-row')[0].click();
    fixture.detectChanges();
    const name = byTestId(fixture, 'sbp-row-name-input') as HTMLInputElement;
    name.value = 'TEST банк первый';
    name.dispatchEvent(new Event('input', { bubbles: true }));
    byTestId(fixture, 'sbp-row-save')?.click();
    await settle(fixture);

    expect(byTestId(fixture, 'sbp-row-name-input')).toBeNull();
    expect(api.rows.mock.calls.length).toBe(read + 1);
    expect(textOf(byTestId(fixture, 'sbp-ref-notice'))).toContain('changed elsewhere');
    expect(textOf(byTestId(fixture, 'sbp-ref-notice'))).toContain('sbp.common.stale_refreshed');
  });
});
