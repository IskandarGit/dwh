import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { SMTDrawerService } from '@shared/ui-kit/components/drawer';
import { SMTModalService } from '@shared/ui-kit/components/modal';
import { SbpLoad, SbpLoadsApiService, SbpSheetView } from '../sbp-loads.api';
import { aCard, aCheckView, aColumnsView, aLoad, byTestId, permissions, settle, textOf } from '../sbp-testing';
import { SbpLoadCardComponent } from './load-card.component';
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

async function render(options: { id?: string; load?: SbpLoad; allowed?: boolean } = {}) {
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
  const drawer = { open: vi.fn(() => ({ close: vi.fn(), afterClosed: () => of(undefined), componentInstance: null })) };
  const modal = { confirm: vi.fn(() => of(true)) };
  TestBed.configureTestingModule({
    imports: [SbpUploadComponent],
    providers: [
      provideRouter([]),
      permissions(options.allowed ?? true),
      { provide: SbpLoadsApiService, useValue: api },
      { provide: SMTDrawerService, useValue: drawer },
      { provide: SMTModalService, useValue: modal },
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
  return { fixture, api, drawer, modal, navigate };
}

type Fixture = Awaited<ReturnType<typeof render>>['fixture'];

const current = (fixture: Fixture) =>
  byTestId(fixture, 'sbp-upload-steps')?.querySelector('[aria-current="step"]')?.getAttribute('data-step');
const button = (fixture: Fixture, id: string) => byTestId(fixture, id) as HTMLButtonElement;
const icon = (fixture: Fixture, id: string) => textOf(byTestId(fixture, id)?.querySelector('.smt-button__icon'));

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
    expect(button(fixture, 'sbp-upload-next').disabled).toBe(true);
    expect(button(fixture, 'sbp-upload-back').disabled).toBe(true);
  });

  it('keeps the buttons of a step in the line of the title: back, on and close, the arrows with no words', async () => {
    const { fixture } = await render({ id: '7' });

    const actions = byTestId(fixture, 'sbp-upload-actions');
    expect(actions?.closest('ui-page-header')).not.toBeNull();
    expect([...(actions?.children ?? [])].map((child) => child.getAttribute('data-testid'))).toEqual([
      'sbp-upload-back',
      'sbp-upload-next',
      'sbp-upload-close',
    ]);
    expect(icon(fixture, 'sbp-upload-back')).toBe('arrow_back');
    expect(icon(fixture, 'sbp-upload-next')).toBe('arrow_forward');
    expect(textOf(button(fixture, 'sbp-upload-back')).replace('arrow_back', '')).toBe('');
    expect(button(fixture, 'sbp-upload-back').getAttribute('aria-label')).toBe('Назад: Файл и лист');
    expect(button(fixture, 'sbp-upload-next').getAttribute('aria-label')).toBe('Дальше: Что в каждой колонке');
    expect(textOf(byTestId(fixture, 'sbp-upload-close'))).toContain('Закрыть');
    expect(textOf(byTestId(fixture, 'sbp-upload-file-name'))).toBe('TEST-load.xlsx');
    // The sheet stands in the head beside the file, not as a title of the step.
    expect(textOf(byTestId(fixture, 'sbp-upload-sheet-name'))).toMatch(/^Лист «.+»$/);
    expect(byTestId(fixture, 'sbp-upload-sheet-name')?.closest('.sbp-wizard__head')).not.toBeNull();
    // No bar of buttons at the bottom of the page.
    expect((fixture.nativeElement as HTMLElement).querySelector('.sbp-wizard__actions')).toBeNull();
  });

  it('walks the steps with the arrows and turns "on" into a sign of loading at the last step', async () => {
    const { fixture } = await render({ id: '7' });

    button(fixture, 'sbp-upload-next').click();
    await settle(fixture);
    expect(current(fixture)).toBe('3');
    expect(byTestId(fixture, 'sbp-upload')?.classList.contains('sbp-wizard--fill')).toBe(true);

    button(fixture, 'sbp-upload-next').click();
    await settle(fixture);
    expect(current(fixture)).toBe('4');
    expect(icon(fixture, 'sbp-upload-next')).toBe('upload');
    expect(button(fixture, 'sbp-upload-next').classList.contains('smt-button--primary')).toBe(true);
    expect(button(fixture, 'sbp-upload-next').getAttribute('aria-label')).toBe('Загрузить');
    expect(textOf(button(fixture, 'sbp-upload-next')).replace('upload', '')).toBe('');

    button(fixture, 'sbp-upload-back').click();
    await settle(fixture);
    expect(current(fixture)).toBe('3');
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

  it('opens an unfinished load on the step of the header and sends the place a person typed', async () => {
    const { fixture, api } = await render({ id: '7' });

    expect(api.get).toHaveBeenCalledWith(7);
    expect(current(fixture)).toBe('2');
    const cell = byTestId(fixture, 'sbp-upload-first-cell') as HTMLInputElement;
    expect(cell.value).toBe('A1');
    cell.value = 'B2';
    cell.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
    byTestId(fixture, 'sbp-upload-apply')?.click();
    await settle(fixture);

    expect(api.setHeader).toHaveBeenCalledWith(7, 'B2', 1);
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
    expect(byTestId(fixture, 'sbp-upload-next')).toBeNull();
    expect(byTestId(fixture, 'sbp-upload-back')).toBeNull();
    expect(byTestId(fixture, 'sbp-upload-more')).not.toBeNull();
    expect(byTestId(fixture, 'sbp-upload-close')).not.toBeNull();

    byTestId(fixture, 'sbp-upload-steps')?.querySelector<HTMLElement>('[data-step="1"]')?.click();
    await settle(fixture);
    await settle(fixture);

    expect(current(fixture)).toBe('4');
    expect(byTestId(fixture, 'sbp-upload-pick')).toBeNull();
  });

  it('gathers what is done with a loaded load in the menu "actions"', async () => {
    const { fixture, api, drawer, modal, navigate } = await render({ id: '7', load: aLoad({ status: 'loaded' }) });
    const menu = fixture.debugElement.query(By.css('[data-testid="sbp-upload-more"]'));

    expect(menu.name).toBe('smt-dropdown-button');
    expect(
      (menu.componentInstance.items() as { id: string; danger?: boolean }[]).map((item) => [item.id, !!item.danger]),
    ).toEqual([
      ['period', false],
      ['replace', false],
      ['about', false],
      ['remove', true],
    ]);

    menu.triggerEventHandler('itemSelect', 'period');
    expect(navigate).toHaveBeenLastCalledWith(['/sbp/data/upload'], { queryParams: { period: 7 } });
    menu.triggerEventHandler('itemSelect', 'replace');
    expect(navigate).toHaveBeenLastCalledWith(['/sbp/data/upload'], { queryParams: { replace: 7 } });

    menu.triggerEventHandler('itemSelect', 'about');
    await settle(fixture);
    expect(drawer.open).toHaveBeenCalledWith(SbpLoadCardComponent, expect.objectContaining({ data: { loadId: 7 } }));
    // The panel is closed: the check reads the card anew, for what the file belongs to may have changed.
    expect(api.card).toHaveBeenCalledTimes(2);

    menu.triggerEventHandler('itemSelect', 'remove');
    await settle(fixture);
    expect(modal.confirm).toHaveBeenCalledWith(expect.objectContaining({ destructive: true }));
    expect(api.delete).toHaveBeenCalledWith(7);
    expect(navigate).toHaveBeenLastCalledWith(['/sbp/data']);
  });

  it('leaves a person who may only look the card of the load alone', async () => {
    const { fixture } = await render({ id: '7', load: aLoad({ status: 'loaded' }), allowed: false });

    const menu = fixture.debugElement.query(By.css('[data-testid="sbp-upload-more"]'));
    expect((menu.componentInstance.items() as { id: string }[]).map((item) => item.id)).toEqual(['about']);
  });

  it('does not leave the step of the header while the cut of the sheet is being saved', async () => {
    const { fixture } = await render({ id: '7' });
    const header = fixture.debugElement.query(By.css('app-sbp-upload-header'));

    header.triggerEventHandler('working', true);
    fixture.detectChanges();
    expect(button(fixture, 'sbp-upload-next').disabled).toBe(true);
    expect(button(fixture, 'sbp-upload-back').disabled).toBe(true);
    byTestId(fixture, 'sbp-upload-steps')?.querySelector<HTMLElement>('[data-step="3"]')?.click();
    await settle(fixture);
    await settle(fixture);
    expect(current(fixture)).toBe('2');

    header.triggerEventHandler('working', false);
    fixture.detectChanges();
    expect(button(fixture, 'sbp-upload-next').disabled).toBe(false);
  });

  it('names the button "back" plainly on the first step, where there is no step to go back to', async () => {
    const { fixture } = await render();

    expect(button(fixture, 'sbp-upload-back').getAttribute('aria-label')).toBe('Назад');
  });
});
