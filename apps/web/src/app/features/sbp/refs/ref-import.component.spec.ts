import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { SbpRef, SbpRefsApiService, SbpSheetImport, SbpSheetPreview } from '../sbp-refs.api';
import { aRef, byTestId, settle, textOf } from '../sbp-testing';
import { SbpRefImportComponent } from './ref-import.component';

const inWindow = (id: string) => document.body.querySelector<HTMLElement>(`[data-testid="${id}"]`);

const preview: SbpSheetPreview = {
  sheet: 'Банк',
  sheets: ['Банк', 'Район'],
  headerRow: 1,
  rowCount: 3,
  columns: [
    { index: 0, name: 'Код', samples: ['01', '02'] },
    { index: 1, name: 'Название', samples: ['TEST 1', 'TEST 2'] },
  ],
} as SbpSheetPreview;

const result = {
  ref: aRef({ rowCount: 4 }),
  sheet: 'Банк',
  added: 2,
  refusedCount: 1,
  refused: [{ rowNo: 4, reasons: [{ messageKey: 'error.sbp.row_code_required', params: {} }] }],
} as unknown as SbpSheetImport;

async function render(sheet: SbpSheetPreview = preview, book: SbpRef = aRef()) {
  const api = { previewSheet: vi.fn(() => of(sheet)), importSheet: vi.fn(() => of(result)) };
  TestBed.configureTestingModule({
    imports: [SbpRefImportComponent],
    providers: [{ provide: SbpRefsApiService, useValue: api }],
  });
  const fixture = TestBed.createComponent(SbpRefImportComponent);
  fixture.componentRef.setInput('ref', book);
  const loaded: SbpRef[] = [];
  fixture.componentInstance.loaded.subscribe((book) => loaded.push(book));
  fixture.detectChanges();
  return { fixture, api, loaded };
}

/** A person picks a file in the hidden field the button opens. */
async function pick(fixture: Awaited<ReturnType<typeof render>>['fixture']): Promise<void> {
  const input = byTestId(fixture, 'sbp-import-file') as HTMLInputElement;
  Object.defineProperty(input, 'files', { value: [new File(['x'], 'refs.xlsx')], configurable: true });
  input.dispatchEvent(new Event('change'));
  await settle(fixture);
}

describe('SbpRefImportComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('starts with a button of the kit over a hidden file field', async () => {
    const { fixture } = await render();

    expect(byTestId(fixture, 'sbp-import-open')?.classList.contains('smt-button')).toBe(true);
    expect((byTestId(fixture, 'sbp-import-file') as HTMLInputElement).hidden).toBe(true);
  });

  it('reads the picked file and asks what every column of the sheet is, in selects of the kit', async () => {
    const { fixture, api } = await render();
    await pick(fixture);

    expect(api.previewSheet).toHaveBeenCalledWith(1, expect.any(File), '');
    expect(textOf(inWindow('sbp-import-name'))).toBe('refs.xlsx');
    expect(inWindow('sbp-import-sheet')?.tagName).toBe('SMT-SELECT');
    expect(textOf(inWindow('sbp-import-target-0')?.querySelector('.smt-select__value'))).toBe('Код');
    expect(inWindow('sbp-import')?.querySelectorAll('select').length).toBe(0);
    expect(inWindow('sbp-import-columns')?.closest('.table-card')).not.toBeNull();
  });

  it('takes a sheet with no column for the code or the name and says what happens then', async () => {
    const bare = {
      ...preview,
      columns: [
        { index: 0, name: 'TEST suffix', samples: ['a'] },
        { index: 1, name: 'TEST link', samples: ['001'] },
      ],
    } as SbpSheetPreview;
    const composite = { id: 9, name: 'TEST полное название', type: 'composite', hidden: false, parts: ['name'] };
    const { fixture, api } = await render(bare, aRef({ columns: [composite as unknown as SbpRef['columns'][number]] }));
    await pick(fixture);

    const notes = [...document.body.querySelectorAll('[data-testid="sbp-import-note"]')].map((note) => textOf(note));
    expect(notes.length).toBe(2);
    expect(notes[0]).toContain('программа поставит сама');
    expect(notes[1]).toContain('составная колонка «TEST полное название»');
    const offered = [...document.body.querySelectorAll('[data-testid="sbp-import-target-0"]')];
    expect(offered.length).toBe(1);

    inWindow('sbp-import-actions')?.querySelector<HTMLElement>('[data-testid="form-submit"]')?.click();
    await settle(fixture);

    expect(inWindow('sbp-import-errors')).toBeNull();
    expect(api.importSheet).toHaveBeenCalledWith(
      1,
      expect.any(File),
      expect.objectContaining({ codeColumn: null, nameColumn: null, newColumns: '0,1' }),
    );
  });

  it('warns that rows will be left nameless when the book has no composite column either', async () => {
    const bare = { ...preview, columns: [{ index: 0, name: 'Код', samples: ['01'] }] } as SbpSheetPreview;
    const { fixture } = await render(bare);
    await pick(fixture);

    const notes = [...document.body.querySelectorAll('[data-testid="sbp-import-note"]')].map((note) => textOf(note));
    expect(notes.length).toBe(1);
    expect(notes[0]).toContain('составной колонки в справочнике нет');
  });

  it('says nothing more when the sheet has both the code and the name', async () => {
    const { fixture } = await render();
    await pick(fixture);

    expect(document.body.querySelectorAll('[data-testid="sbp-import-note"]').length).toBe(0);
  });

  it('loads the rows, lists the refused ones and leaves only "close"', async () => {
    const { fixture, api, loaded } = await render();
    await pick(fixture);

    const submit = () => inWindow('sbp-import-actions')?.querySelector<HTMLElement>('[data-testid="form-submit"]');
    submit()?.click();
    await settle(fixture);

    expect(api.importSheet).toHaveBeenCalledTimes(1);
    expect(loaded.length).toBe(1);
    expect(inWindow('sbp-import-done')?.tagName).toBe('SMT-ALERT');
    expect(document.body.querySelectorAll('[data-testid="sbp-import-refused-row"]').length).toBe(1);
    expect(inWindow('sbp-import-actions')?.querySelector('[data-testid="form-cancel"]')).toBeNull();
    expect(textOf(submit())).toBe('Закрыть');
  });
});
