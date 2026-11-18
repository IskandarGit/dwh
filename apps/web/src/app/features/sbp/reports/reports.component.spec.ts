import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Observable, Subject, of, throwError } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { PermissionService } from '@core/services/permission.service';
import { ReportCatalogApi } from '@shared/entity/report/report-catalog.api';
import { SMTDrawerService } from '@shared/ui-kit/components/drawer';
import { SMTModalService } from '@shared/ui-kit/components/modal';
import { SbpLoadsApiService } from '../sbp-loads.api';
import { allByTestId, byTestId, settle, textOf } from '../sbp-testing';
import { SbpReportExplainComponent } from './report-explain.component';
import { SbpReportsComponent } from './reports.component';
import { SbpFormat } from './sbp-report-format';
import { SbpFormatsView, SbpReportSpec, SbpReportsApiService, SbpScreenView, emptySpec } from './sbp-reports.api';
import { aField, aFormats, aSaved, aScreen, aSpec, aStandard, aTable } from './sbp-reports-testing';

/** The answer for a report with nothing on its shelves. */
function emptyScreen(): SbpScreenView {
  return aScreen({
    spec: emptySpec(),
    shelves: { rows: [], cols: [], values: [], filters: [] },
    table: aTable({ error: 'no_values', lines: [], cols: [], values: [], shortValues: [] }),
  });
}

async function render(
  rights: string[] = ['sbp.reports.edit', 'sbp.loads.edit', 'md.settings.update'],
  screens?: (spec: SbpReportSpec) => Observable<SbpScreenView>,
  formats: SbpFormatsView = aFormats({ canEdit: false }),
) {
  const asked: SbpReportSpec[] = [];
  const api = {
    screen: vi.fn((spec: SbpReportSpec): Observable<SbpScreenView> => {
      asked.push(spec);
      if (screens) return screens(spec);
      // The server answers with the layout it was asked for; the sample table stands for any counted one.
      return of(spec.values.length ? aScreen({ spec }) : { ...emptyScreen(), spec });
    }),
    explain: vi.fn(() => of({ value: 'Plan', parts: [{ name: 'Plan', n: 1, rows: [] }] })),
    excel: vi.fn((_token: string, _name: string, _format: SbpFormat | null) => of(new Blob(['x']))),
    formats: vi.fn(() => of(formats)),
    saveFormat: vi.fn((name: string, format: SbpFormat) =>
      of({ ...formats, active: 'u:9', revision: formats.revision + 1, saved: [{ id: 'u:9', name, format }] }),
    ),
    chooseFormat: vi.fn((id: string, revision: number) => of({ ...formats, active: id, revision: revision + 1 })),
    list: vi.fn(() =>
      of({
        items: [{ id: 3, name: 'By districts', mine: true, shared: false, ownerName: 'TEST author', modifiedAt: '' }],
        hasMore: false,
      }),
    ),
    get: vi.fn(() => of(aSaved())),
    save: vi.fn((name: string, spec: SbpReportSpec, format: SbpFormat | null) =>
      of(aSaved({ id: 9, name, spec, format })),
    ),
    delete: vi.fn(() => of(undefined)),
  };
  const loads = {
    setPeriod: vi.fn(() => of({})),
    setKey: vi.fn(() => of({})),
    clearKey: vi.fn(() => of({})),
    keyOptions: vi.fn(() => of([])),
    readAt: vi.fn(),
  };
  const drawer = { open: vi.fn() };
  TestBed.configureTestingModule({
    imports: [SbpReportsComponent],
    providers: [
      { provide: SbpReportsApiService, useValue: api },
      { provide: SbpLoadsApiService, useValue: loads },
      { provide: SMTDrawerService, useValue: drawer },
      { provide: SMTModalService, useValue: { confirm: vi.fn(() => of(true)) } },
      { provide: ReportCatalogApi, useValue: { roles: vi.fn(() => of({ items: [], hasMore: false })) } },
      {
        provide: PermissionService,
        useValue: { hasPermission: (form: string, action: string) => rights.includes(`${form}.${action}`) },
      },
    ],
  });
  const fixture = TestBed.createComponent(SbpReportsComponent);
  await settle(fixture);
  const child = (selector: string) => fixture.debugElement.query(By.css(selector));
  return { fixture, api, loads, drawer, asked, child };
}

/** Where the browser keeps the choice to hide the fields and the shelves. */
const BUILDER_KEY = 'smc_sbp_reports_builder';

describe('SbpReportsComponent', () => {
  afterEach(() => {
    localStorage.removeItem(BUILDER_KEY);
    TestBed.resetTestingModule();
  });

  it('says "loading" in the fields card until the first answer; an answer that did not come is asked again', async () => {
    const first = new Subject<SbpScreenView>();
    let calls = 0;
    const { fixture, api } = await render(undefined, () => (calls++ === 0 ? first : of(emptyScreen())));

    expect(byTestId(fixture, 'sbp-rpt-fields-loading')).not.toBeNull();
    expect(byTestId(fixture, 'sbp-rpt-dims')).toBeNull();

    first.error({ status: 500, title: 'x', detail: 'TEST no answer' });
    await settle(fixture);
    expect(byTestId(fixture, 'sbp-rpt-fields-loading')).toBeNull();
    expect(textOf(byTestId(fixture, 'sbp-rpt-error'))).toContain('TEST no answer');

    byTestId(fixture, 'sbp-rpt-fields-retry')?.click();
    await settle(fixture);
    expect(api.screen).toHaveBeenCalledTimes(2);
    expect(byTestId(fixture, 'sbp-rpt-fields-failed')).toBeNull();
    expect(byTestId(fixture, 'sbp-rpt-error')).toBeNull();
    expect(byTestId(fixture, 'sbp-rpt-dims')).not.toBeNull();
  });

  it('asks the server for the fields at once and shows the page of the kit with the parts of the screen', async () => {
    const { fixture, api, asked } = await render();

    expect(asked).toEqual([emptySpec()]);
    expect(api.list).toHaveBeenCalled();
    expect(fixture.nativeElement.querySelector('ui-page-header')).not.toBeNull();
    for (const part of [
      'app-sbp-report-saved',
      'app-sbp-report-fields',
      'app-sbp-report-shelves',
      'app-sbp-report-table',
      'app-sbp-report-sources',
    ]) {
      expect(fixture.nativeElement.querySelector(part), part).not.toBeNull();
    }
    expect(allByTestId(fixture, 'sbp-rpt-field').length).toBe(4);
  });

  it('counts the report anew at every change of the layout', async () => {
    const { fixture, asked, child } = await render();

    child('app-sbp-report-fields').triggerEventHandler('put', { field: aField(), shelf: 'rows' });
    child('app-sbp-report-fields').triggerEventHandler('put', {
      field: aField({ t: 'measure', dim: null, name: 'Plan' }),
      shelf: 'values',
    });
    await settle(fixture);

    expect(asked.length).toBe(3);
    expect(asked[2].rows).toEqual([{ t: 'level', dim: '5' }]);
    expect(asked[2].values).toEqual([{ t: 'measure', name: 'Plan', agg: 'sum', div: 1 }]);
    expect(byTestId(fixture, 'sbp-rpt-table')).not.toBeNull();
  });

  it('opens the setting of a chip under the shelves and closes it by the same button', async () => {
    const { fixture, child } = await render();
    child('app-sbp-report-fields').triggerEventHandler('put', {
      field: aField({ t: 'measure', name: 'Plan' }),
      shelf: 'values',
    });
    await settle(fixture);

    child('app-sbp-report-shelves').triggerEventHandler('setup', { shelf: 'values', i: 0 });
    await settle(fixture);
    expect(byTestId(fixture, 'sbp-rpt-setup')).not.toBeNull();

    child('app-sbp-report-shelves').triggerEventHandler('setup', { shelf: 'values', i: 0 });
    await settle(fixture);
    expect(byTestId(fixture, 'sbp-rpt-setup')).toBeNull();
  });

  it('hides the fields and the shelves together by the one button "builder", and shows them again', async () => {
    const { fixture } = await render();
    const builder = byTestId(fixture, 'sbp-rpt-toggle-builder')!;
    expect(builder.getAttribute('aria-pressed')).toBe('true');
    expect(byTestId(fixture, 'sbp-rpt-toggle-fields')).toBeNull();
    expect(byTestId(fixture, 'sbp-rpt-toggle-layout')).toBeNull();

    builder.click();
    await settle(fixture);

    expect(fixture.nativeElement.querySelector('app-sbp-report-fields')).toBeNull();
    expect(fixture.nativeElement.querySelector('app-sbp-report-shelves')).toBeNull();
    expect(builder.getAttribute('aria-pressed')).toBe('false');
    expect(fixture.nativeElement.querySelector('.sbp-rpt-grid--wide app-sbp-report-table')).not.toBeNull();
    expect(localStorage.getItem(BUILDER_KEY)).toBe('off');

    builder.click();
    await settle(fixture);

    expect(fixture.nativeElement.querySelector('app-sbp-report-fields')).not.toBeNull();
    expect(fixture.nativeElement.querySelector('app-sbp-report-shelves')).not.toBeNull();
    expect(localStorage.getItem(BUILDER_KEY)).toBe('on');
  });

  it('opens with the builder hidden when the browser remembers it hidden', async () => {
    localStorage.setItem(BUILDER_KEY, 'off');

    const { fixture } = await render();

    expect(fixture.nativeElement.querySelector('app-sbp-report-fields')).toBeNull();
    expect(fixture.nativeElement.querySelector('app-sbp-report-shelves')).toBeNull();
    expect(byTestId(fixture, 'sbp-rpt-toggle-builder')!.getAttribute('aria-pressed')).toBe('false');
    expect(fixture.nativeElement.querySelector('app-sbp-report-table')).not.toBeNull();
  });

  it('keeps the head of the page in one line: the title, the saved reports, "builder", "save" and "more"', async () => {
    const { fixture } = await render();

    const head = fixture.nativeElement.querySelector('.sbp-rpt-head') as HTMLElement;
    expect([...head.children].map((node) => node.tagName)).toEqual(['UI-PAGE-HEADER', 'APP-SBP-REPORT-SAVED']);
    const bar = byTestId(fixture, 'sbp-rpt-saved')!;
    expect([...bar.children].map((node) => node.getAttribute('data-testid') ?? node.className)).toEqual([
      'sbp-rpt-saved-pick',
      'sbp-spacer',
      'sbp-rpt-toggle-builder',
      'sbp-rpt-save',
      'sbp-rpt-more',
    ]);
    // Nothing of the report itself stands in the head of the page: the download went to the head of the report.
    expect(head.querySelector('[data-testid="sbp-rpt-excel"]')).toBeNull();
  });

  it('puts the download and the whole window in the head of the report card, as signs with names', async () => {
    // A person who may only look: no format to choose, so the head of the report holds these two alone.
    const { fixture } = await render(['sbp.loads.edit']);

    const tools = byTestId(fixture, 'sbp-rpt-report')!.querySelector('.sbp-section__head .sbp-rpt-tools')!;
    expect([...tools.children].map((node) => node.getAttribute('data-testid'))).toEqual([
      'sbp-rpt-excel',
      'sbp-rpt-full',
    ]);
    const excel = byTestId(fixture, 'sbp-rpt-excel') as HTMLButtonElement;
    expect(excel.classList.contains('smt-button--icon-only')).toBe(true);
    expect(excel.getAttribute('aria-label')).toBeTruthy();
    // A report with nothing on its shelves has no table to download.
    expect(excel.disabled).toBe(true);
  });

  it('shows what a number is made of in the side panel of the kit', async () => {
    const { api, drawer, child } = await render();

    child('app-sbp-report-table').triggerEventHandler('asked', {
      rowKey: '01',
      colKey: '2026-01',
      value: 0,
      title: 'North · January 2026',
      text: '100',
    });

    expect(api.explain).toHaveBeenCalledWith(emptySpec(), '01', '2026-01', 0, expect.any(String));
    expect(drawer.open).toHaveBeenCalledWith(
      SbpReportExplainComponent,
      expect.objectContaining({ data: expect.objectContaining({ title: 'North · January 2026', text: '100' }) }),
    );
  });

  it('keeps the source of the period and what the whole file belongs to in the load and counts the report anew', async () => {
    const { fixture, loads, asked, child } = await render();
    const before = asked.length;

    child('app-sbp-report-sources').triggerEventHandler('period', { loadId: 7, source: 'load' });
    child('app-sbp-report-sources').triggerEventHandler('key', { loadId: 7, bookId: 13, code: '312' });
    child('app-sbp-report-sources').triggerEventHandler('key', { loadId: 7, bookId: 13, code: null });
    await settle(fixture);

    expect(loads.readAt).toHaveBeenCalledWith(7, 3);
    expect(loads.readAt.mock.invocationCallOrder[0]).toBeLessThan(loads.setPeriod.mock.invocationCallOrder[0]);
    expect(loads.setPeriod).toHaveBeenCalledWith(7, 'load', expect.any(String));
    expect(loads.setKey).toHaveBeenCalledWith(7, 13, '312');
    expect(loads.clearKey).toHaveBeenCalledWith(7, 13);
    expect(asked.length).toBe(before + 3);
  });

  it('keeps the way a load reaches a cut in the report itself', async () => {
    const { fixture, asked, child } = await render();

    child('app-sbp-report-sources').triggerEventHandler('path', { dim: '5', loadId: 7, key: 'C>12' });
    await settle(fixture);

    expect(asked.at(-1)!.levels['5']).toEqual({ paths: { '7': 'C>12' } });
  });

  it('opens a saved report, saves the layout under a name and says so', async () => {
    const { fixture, api, asked, child } = await render();

    child('app-sbp-report-saved').triggerEventHandler('opened', 3);
    await settle(fixture);
    expect(api.get).toHaveBeenCalledWith(3);
    expect(asked.at(-1)).toEqual(aSpec());
    expect(textOf(byTestId(fixture, 'sbp-rpt-title'))).toBe('By districts');

    child('app-sbp-report-saved').triggerEventHandler('saved', 'Plan and fact');
    await settle(fixture);
    expect(api.save).toHaveBeenCalledWith('Plan and fact', aSpec(), null);
    expect(byTestId(fixture, 'sbp-rpt-note')?.tagName).toBe('SMT-ALERT');
    expect(textOf(byTestId(fixture, 'sbp-rpt-title'))).toBe('Plan and fact');
  });

  it('removes the open report and starts a new one with nothing on the shelves', async () => {
    const { fixture, api, asked, child } = await render();
    child('app-sbp-report-saved').triggerEventHandler('opened', 3);
    await settle(fixture);

    child('app-sbp-report-saved').triggerEventHandler('removed', undefined);
    await settle(fixture);
    expect(api.delete).toHaveBeenCalledWith(3);

    child('app-sbp-report-saved').triggerEventHandler('created', undefined);
    await settle(fixture);
    expect(asked.at(-1)).toEqual(emptySpec());
  });

  it('downloads the table of the counted report; counts it again when the server no longer keeps it', async () => {
    const { fixture, api, child } = await render();
    child('app-sbp-report-fields').triggerEventHandler('put', {
      field: aField({ t: 'measure', name: 'Plan' }),
      shelf: 'values',
    });
    await settle(fixture);
    const counts = api.screen.mock.calls.length;
    api.excel.mockReturnValueOnce(throwError(() => ({ status: 404, title: 'gone' })));
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);
    URL.createObjectURL = vi.fn(() => 'blob:x');
    URL.revokeObjectURL = vi.fn();

    byTestId(fixture, 'sbp-rpt-excel')!.click();
    await settle(fixture);

    expect(api.excel).toHaveBeenCalledTimes(2);
    expect(api.excel).toHaveBeenLastCalledWith('token-1', '', aStandard());
    expect(api.screen.mock.calls.length).toBe(counts + 1);
    expect(click).toHaveBeenCalledTimes(1);
    click.mockRestore();
  });

  it('says what the server refused', async () => {
    const { fixture, api, child } = await render();
    api.screen.mockReturnValueOnce(throwError(() => ({ status: 500, title: 'TEST refusal', detail: 'TEST refusal' })));

    child('app-sbp-report-fields').triggerEventHandler('put', { field: aField(), shelf: 'rows' });
    await settle(fixture);

    expect(byTestId(fixture, 'sbp-rpt-error')?.tagName).toBe('SMT-ALERT');
    expect(textOf(byTestId(fixture, 'sbp-rpt-error'))).toContain('TEST refusal');
  });

  it('gives a person who may only look no way to save a report or to change a load', async () => {
    const { fixture, child } = await render([]);

    expect(byTestId(fixture, 'sbp-rpt-save')).toBeNull();
    const more = child('[data-testid="sbp-rpt-more"]').componentInstance.items() as { id: string }[];
    expect(more.map((item) => item.id)).toEqual(['new']);
    byTestId(fixture, 'sbp-rpt-sources-toggle')!.click();
    await settle(fixture);
    expect(byTestId(fixture, 'sbp-rpt-src-period-select')).toBeNull();
    expect(allByTestId(fixture, 'sbp-rpt-src').length).toBe(1);
  });

  it('counts the report anew when a load was changed elsewhere and keeps the refusal in view', async () => {
    const { fixture, loads, asked, child } = await render();
    const before = asked.length;
    loads.setKey.mockReturnValueOnce(
      throwError(() => ({ title: 'x', status: 409, code: 'revision_conflict', detail: 'changed elsewhere' })),
    );

    child('app-sbp-report-sources').triggerEventHandler('key', { loadId: 7, bookId: 13, code: '312' });
    await settle(fixture);

    expect(asked.length).toBe(before + 1);
    expect(textOf(byTestId(fixture, 'sbp-rpt-error'))).toContain('Запись уже изменил другой пользователь');
    expect(child('app-sbp-report-sources').componentInstance.redraw()).toBe(1);
    expect(child('app-sbp-report-sources').componentInstance.busy()).toBe(false);
    // The next change is made from the revision the report counted anew shows.
    child('app-sbp-report-sources').triggerEventHandler('key', { loadId: 7, bookId: 13, code: '312' });
    await settle(fixture);
    expect(loads.readAt).toHaveBeenCalledTimes(2);
    expect(asked.length).toBe(before + 2);
  });

  it('shows a person without the right to format the report in the format chosen, with no way to change it', async () => {
    const { fixture, api } = await render(['sbp.loads.edit'], undefined, aFormats({ active: 'sb', canEdit: false }));

    expect(api.formats).toHaveBeenCalledTimes(1);
    expect(byTestId(fixture, 'sbp-fmt-bar')).toBeNull();
    expect(byTestId(fixture, 'sbp-fmt-panel')).toBeNull();
    expect(byTestId(fixture, 'sbp-rpt-grip')).toBeNull();
  });

  it('draws the table in the format in force and downloads Excel in the same', async () => {
    const formats = aFormats({ active: 'sb' });
    const { fixture, api, child } = await render(undefined, undefined, formats);
    child('app-sbp-report-fields').componentInstance.put.emit({
      field: aField({ t: 'measure', name: 'Plan' }),
      shelf: 'values',
    });
    await settle(fixture);

    expect(byTestId(fixture, 'sbp-rpt-wrap')!.getAttribute('data-look')).toBe('sheet');
    byTestId(fixture, 'sbp-rpt-excel')!.click();
    await settle(fixture);

    expect(api.excel).toHaveBeenLastCalledWith('token-1', '', formats.presets[1].format);
  });

  it('opens the panel "format", picks a part by a click and changes this report alone', async () => {
    const { fixture, api, child } = await render(undefined, undefined, aFormats({ canEdit: false }));
    child('app-sbp-report-fields').componentInstance.put.emit({
      field: aField({ t: 'measure', name: 'Plan' }),
      shelf: 'values',
    });
    await settle(fixture);

    expect(byTestId(fixture, 'sbp-fmt-look')).toBeNull();
    // The format stands in the head of the report card, before the download.
    const tools = byTestId(fixture, 'sbp-rpt-report')!.querySelector('.sbp-section__head .sbp-rpt-tools')!;
    expect([...tools.children].map((node) => node.tagName)).toEqual(['APP-SBP-REPORT-FORMAT-BAR', 'BUTTON', 'BUTTON']);
    byTestId(fixture, 'sbp-fmt-toggle')!.click();
    await settle(fixture);
    expect(byTestId(fixture, 'sbp-fmt-panel')).not.toBeNull();
    expect(byTestId(fixture, 'sbp-rpt-format-hint')).not.toBeNull();

    allByTestId(fixture, 'sbp-rpt-row')[0].querySelector('th')!.click();
    await settle(fixture);
    expect(allByTestId(fixture, 'sbp-rpt-row')[0].classList.contains('sbp-rpt-table__selr')).toBe(true);
    allByTestId(fixture, 'sbp-fmt-fill-swatch')[6].click();
    await settle(fixture);

    expect(byTestId(fixture, 'sbp-rpt-wrap')!.getAttribute('data-look')).toBe('sheet');
    expect(allByTestId(fixture, 'sbp-rpt-row')[0].querySelector('th')!.style.backgroundColor).toBe(
      'rgb(255, 242, 204)',
    );
    expect(textOf(byTestId(fixture, 'sbp-fmt-note'))).toContain('1');

    child('app-sbp-report-saved').componentInstance.saved.emit('TEST own look');
    await settle(fixture);
    expect(api.save).toHaveBeenLastCalledWith('TEST own look', expect.anything(), {
      parts: { grand: { fill: '#FFF2CC' } },
    });
  });

  it('takes what a saved report changes with the report and drops it for a new one', async () => {
    const { fixture, api, child } = await render();
    api.get.mockReturnValueOnce(of(aSaved({ format: { rowH: 44 } })));

    child('app-sbp-report-saved').componentInstance.opened.emit(3);
    await settle(fixture);
    expect(byTestId(fixture, 'sbp-rpt-table')!.style.getPropertyValue('--sbp-f-row')).toBe('44px');

    child('app-sbp-report-saved').componentInstance.created.emit();
    await settle(fixture);
    child('app-sbp-report-fields').componentInstance.put.emit({
      field: aField({ t: 'measure', name: 'Plan' }),
      shelf: 'values',
    });
    await settle(fixture);
    expect(byTestId(fixture, 'sbp-rpt-wrap')!.getAttribute('data-look')).toBe('plain');
  });

  it('lets a person with the right choose the format of the organization and save it under a name', async () => {
    const { fixture, api, child } = await render(undefined, undefined, aFormats());

    child('app-sbp-report-format-bar').componentInstance.chosen.emit('sb');
    await settle(fixture);
    expect(api.chooseFormat).toHaveBeenCalledWith('sb', 0);

    byTestId(fixture, 'sbp-fmt-toggle')!.click();
    await settle(fixture);
    child('app-sbp-report-format').componentInstance.scalarSet.emit({ key: 'rowH', value: 40 });
    await settle(fixture);
    expect(textOf(byTestId(fixture, 'sbp-fmt-note'))).not.toBe('');
    child('app-sbp-report-format').componentInstance.saved.emit('TEST look 2');
    await settle(fixture);

    expect(api.saveFormat).toHaveBeenCalledWith('TEST look 2', expect.objectContaining({ rowH: 40, font: 'calibri' }));
    expect(textOf(byTestId(fixture, 'sbp-fmt-message'))).toContain('TEST look 2');
  });
});
