import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { SbpLoad, SbpLoadsApiService, SbpSheetView } from '../sbp-loads.api';
import { aCard, aCheckView, aColumnsView, aLoad, byTestId, permissions, settle, textOf } from '../sbp-testing';
import { SbpUploadComponent } from './upload.component';

const sheetView = {
  header: { firstCell: 'A1', lastRow: 1 },
  guess: { firstCell: 'A1', lastRow: 1 },
  lastRow: 11,
  dataRows: 10,
  grid: {
    letters: ['A', 'B'],
    rows: [{ rowNo: 1, kind: 'header', cells: ['Банк', 'Сумма'] }],
    moreRows: 0,
    moreColumns: 0,
  },
  columns: [{ index: 0, letters: 'A', name: 'Банк', examples: ['01'], filled: 10 }],
} as unknown as SbpSheetView;

async function render(options: { id?: string; load?: SbpLoad } = {}) {
  const load = options.load ?? aLoad({ sheetView });
  const api = {
    get: vi.fn(() => of(load)),
    create: vi.fn(() => of(load)),
    chooseSheet: vi.fn(() => of({ ...load, sheet: 'Sheet2' })),
    setHeader: vi.fn(() => of(load)),
    columns: vi.fn(() => of(aColumnsView())),
    check: vi.fn(() => of(aCheckView({ status: load.status }))),
    card: vi.fn(() => of(aCard())),
    delete: vi.fn(() => of(undefined)),
  };
  TestBed.configureTestingModule({
    imports: [SbpUploadComponent],
    providers: [
      provideRouter([]),
      permissions(true),
      { provide: SbpLoadsApiService, useValue: api },
      {
        provide: ActivatedRoute,
        useValue: {
          paramMap: of(convertToParamMap(options.id ? { id: options.id } : {})),
          snapshot: { queryParamMap: convertToParamMap({}) },
        },
      },
    ],
  });
  const fixture = TestBed.createComponent(SbpUploadComponent);
  const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
  await settle(fixture);
  return { fixture, api, navigate };
}

const current = (fixture: Awaited<ReturnType<typeof render>>['fixture']) =>
  byTestId(fixture, 'sbp-upload-steps')?.querySelector('[aria-current="step"]')?.getAttribute('data-step');

describe('SbpUploadComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('starts on the first of four steps of the step bar of the kit, with nothing to go on with', async () => {
    const { fixture } = await render();

    const steps = [...(byTestId(fixture, 'sbp-upload-steps')?.querySelectorAll('.smt-stepper__step') ?? [])];
    expect(steps.length).toBe(4);
    expect(current(fixture)).toBe('1');
    expect(byTestId(fixture, 'sbp-upload-pick')?.classList.contains('smt-button')).toBe(true);
    expect((byTestId(fixture, 'sbp-upload-file') as HTMLInputElement).hidden).toBe(true);
    expect(byTestId(fixture, 'sbp-upload-sheet')?.tagName).toBe('SMT-SELECT');
    expect((byTestId(fixture, 'sbp-upload-next') as HTMLButtonElement).disabled).toBe(true);
  });

  it('brings the picked file to the server and goes to the address of its load', async () => {
    const { fixture, api, navigate } = await render();

    const input = byTestId(fixture, 'sbp-upload-file') as HTMLInputElement;
    Object.defineProperty(input, 'files', { value: [new File(['x'], 'TEST выгрузка.xlsx')], configurable: true });
    input.dispatchEvent(new Event('change'));
    await settle(fixture);

    expect(api.create).toHaveBeenCalledWith(expect.any(File), null);
    expect(navigate).toHaveBeenCalledWith(['/sbp/data/upload', 7], { replaceUrl: true });
    expect(byTestId(fixture, 'sbp-upload-name')?.tagName).toBe('SMT-TAG');
  });

  it('opens an unfinished load on the step of the header, with the place in fields of the kit', async () => {
    const { fixture, api } = await render({ id: '7' });

    expect(api.get).toHaveBeenCalledWith(7);
    expect(current(fixture)).toBe('2');
    const cell = byTestId(fixture, 'sbp-upload-first-cell') as HTMLInputElement;
    expect(cell.value).toBe('A1');
    expect(cell.closest('smt-control')).not.toBeNull();
    expect(byTestId(fixture, 'sbp-upload-columns')?.tagName).toBe('UI-LOCAL-TABLE');
    expect(byTestId(fixture, 'sbp-upload-grid')).not.toBeNull();
  });

  it('chooses another sheet in the select of the kit', async () => {
    const { fixture, api } = await render({ id: '7' });

    byTestId(fixture, 'sbp-upload-steps')?.querySelector<HTMLElement>('[data-step="1"]')?.click();
    await settle(fixture);
    const sheet = fixture.debugElement.query(By.css('[data-testid="sbp-upload-sheet"]'));
    expect((sheet.componentInstance.options() as { id: string }[]).map((option) => option.id)).toEqual([
      'Sheet1',
      'Sheet2',
    ]);
    sheet.triggerEventHandler('valueChange', 'Sheet2');
    await settle(fixture);

    expect(api.chooseSheet).toHaveBeenCalledWith(7, 'Sheet2');
  });

  it('keeps only the check of a loaded load: a click on an earlier step puts the bar back', async () => {
    const { fixture } = await render({ id: '7', load: aLoad({ status: 'loaded' }) });

    expect(current(fixture)).toBe('4');
    expect(byTestId(fixture, 'sbp-card')).not.toBeNull();
    expect(textOf(byTestId(fixture, 'sbp-upload-to-list'))).not.toBe('');
    expect(byTestId(fixture, 'sbp-upload-next')).toBeNull();

    byTestId(fixture, 'sbp-upload-steps')?.querySelector<HTMLElement>('[data-step="1"]')?.click();
    await settle(fixture);
    await settle(fixture);

    expect(current(fixture)).toBe('4');
    expect(byTestId(fixture, 'sbp-upload-pick')).toBeNull();
  });
});
