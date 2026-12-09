import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { of, throwError } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { SMTDrawerService } from '@shared/ui-kit/components/drawer';
import { SbpLoadsApiService } from '../sbp-loads.api';
import { aColumnsView, aLoadColumn, allByTestId, byTestId, settle, textOf } from '../sbp-testing';
import { SbpColumnSetupComponent, SbpColumnSetupData } from './column-setup.component';
import { SbpUploadColumnsComponent } from './upload-columns.component';

async function render(view = aColumnsView(), openFor: string | null = null) {
  const api = {
    columns: vi.fn(() => of(view)),
    changeColumns: vi.fn(() => of({ ...view, changed: true })),
    resetColumns: vi.fn(() => of(view)),
  };
  const panel = { close: vi.fn(), afterClosed: vi.fn(() => of(undefined)), componentInstance: null };
  const drawer = { open: vi.fn((_component: unknown, _config: { data: SbpColumnSetupData }) => panel) };
  TestBed.configureTestingModule({
    imports: [SbpUploadColumnsComponent],
    providers: [
      { provide: SbpLoadsApiService, useValue: api },
      { provide: SMTDrawerService, useValue: drawer },
    ],
  });
  const fixture = TestBed.createComponent(SbpUploadColumnsComponent);
  fixture.componentRef.setInput('loadId', 7);
  if (openFor) fixture.componentRef.setInput('openFor', openFor);
  const ready: boolean[] = [];
  fixture.componentInstance.ready.subscribe((value) => ready.push(value));
  await settle(fixture);
  return { fixture, api, drawer, panel, ready };
}

type Fixture = Awaited<ReturnType<typeof render>>['fixture'];

/** The line of a column: the row of the table of the kit that holds the mark of the column. */
const row = (fixture: Fixture, letters: string) =>
  (fixture.nativeElement as HTMLElement)
    .querySelector(`[data-testid="sbp-cols-row"][data-letters="${letters}"]`)
    ?.closest<HTMLElement>('[role="row"]') ?? null;

const mark = (fixture: Fixture, letters: string) =>
  fixture.debugElement.query(By.css(`[data-letters="${letters}"] [data-testid="sbp-cols-mark"]`));

describe('SbpUploadColumnsComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('draws every column as one line of the table of the kit, with no field in it', async () => {
    const { fixture, ready } = await render();
    const table = byTestId(fixture, 'sbp-cols-table');

    expect(table?.tagName).toBe('UI-LOCAL-TABLE');
    expect(allByTestId(fixture, 'sbp-cols-row').length).toBe(3);
    expect(table?.querySelectorAll('smt-select, smt-input, select, textarea, input[type="text"]').length).toBe(0);
    expect(allByTestId(fixture, 'sbp-cols-setup').every((button) => button.classList.contains('smt-button'))).toBe(
      true,
    );
    expect(byTestId(fixture, 'sbp-cols-counts')?.querySelectorAll('smt-tag').length).toBe(3);
    expect(ready).toEqual([true]);
  });

  it('says in the line what the column is and names its settings in words', async () => {
    const view = aColumnsView({
      columns: [
        aLoadColumn('A', 'ref:1', { kind: '33', empty: 'skip', req: true }),
        aLoadColumn('B', 'num', { unit: 1000, examples: ['1234567.8912345678', '26'] }),
        aLoadColumn('C', 'text', { hidden: true }),
      ],
      books: [
        {
          id: 1,
          name: 'Bank',
          mainRole: 'Bank',
          rolesOn: false,
          roles: [],
          family: [1],
          kinds: [{ key: '33', name: 'Код (4 знака)' }],
        },
      ],
      empty: { A: 2 },
    });
    const { fixture } = await render(view);

    expect(textOf(row(fixture, 'A')?.querySelector('[data-testid="sbp-cols-what-text"]'))).toContain(
      'Справочник «Bank»',
    );
    expect(textOf(row(fixture, 'A')?.querySelector('[data-testid="sbp-cols-settings"]'))).toContain(
      'по коду «Код (4 знака)» · пустые — не загружать строку',
    );
    // The name in the file and the name in reports stand apart: of a link the second is the name of its field.
    expect(textOf(row(fixture, 'A')?.querySelector('[data-testid="sbp-cols-file-name"]'))).toBe('Column A');
    expect(textOf(row(fixture, 'A')?.querySelector('[data-testid="sbp-cols-name-text"]'))).toBe('Bank');
    expect(textOf(row(fixture, 'C')?.querySelector('[data-testid="sbp-cols-name-text"]'))).toBe('—');
    expect(textOf(row(fixture, 'A')?.querySelector('[data-testid="sbp-cols-empty"]'))).toBe('пустых: 2');
    expect(textOf(row(fixture, 'B')?.querySelector('[data-testid="sbp-cols-what-text"]'))).toContain('Число');
    expect(textOf(row(fixture, 'B')?.querySelector('[data-testid="sbp-cols-settings"]'))).toBe('в тысячах');
    // A long fraction of the file is shown as a number is read; a short value stays as it is.
    expect(textOf(row(fixture, 'B')?.querySelector('[data-testid="sbp-cols-examples"]'))).toMatch(
      /^1\s234\s567,89 · 26$/,
    );
    expect(textOf(row(fixture, 'C')?.querySelector('[data-testid="sbp-cols-what-text"]'))).toContain('Не загружать');
  });

  it('opens the side panel of a column with the columns as they stand and sends its changes to the server', async () => {
    const { fixture, api, drawer } = await render();

    row(fixture, 'B')?.querySelector<HTMLElement>('[data-testid="sbp-cols-setup"]')?.click();
    await settle(fixture);

    expect(drawer.open).toHaveBeenCalledTimes(1);
    const [component, config] = drawer.open.mock.calls[0];
    expect(component).toBe(SbpColumnSetupComponent);
    expect(config.data.letters()).toBe('B');
    expect(config.data.shown().map((column) => column.letters)).toEqual(['A', 'B', 'C']);

    config.data.change([{ letters: 'B', hidden: true }]);
    await settle(fixture);
    expect(api.changeColumns).toHaveBeenCalledWith(7, [{ letters: 'B', hidden: true }]);
    expect(config.data.view()?.changed).toBe(true);
    expect(byTestId(fixture, 'sbp-cols-reset')?.classList.contains('smt-button')).toBe(true);
  });

  it('opens the panel of the column the check asked for as soon as the columns are read, and only once', async () => {
    const { fixture, drawer } = await render(aColumnsView(), 'A');

    expect(drawer.open).toHaveBeenCalledTimes(1);
    expect(drawer.open.mock.calls[0][1].data.letters()).toBe('A');
    await settle(fixture);
    expect(drawer.open).toHaveBeenCalledTimes(1);

    TestBed.resetTestingModule();
    const none = await render(aColumnsView(), 'ZZ');
    expect(none.drawer.open).not.toHaveBeenCalled();
  });

  it('gathers the marked columns in a bar under the table and applies one choice to all of them', async () => {
    const { fixture, api } = await render();

    expect(byTestId(fixture, 'sbp-cols-bulk')).toBeNull();
    for (const letters of ['A', 'B']) mark(fixture, letters).triggerEventHandler('smtCheckedChange', true);
    fixture.detectChanges();
    expect(textOf(byTestId(fixture, 'sbp-cols-bulk'))).toContain('(A, B)');
    // The bar takes the place of the line of counts: the table does not move.
    expect(byTestId(fixture, 'sbp-cols-counts')).toBeNull();
    expect(byTestId(fixture, 'sbp-cols-bulk')?.closest('[data-testid="sbp-cols-foot"]')).not.toBeNull();

    const choice = fixture.debugElement.query(By.css('[data-testid="sbp-cols-bulk-choice"]'));
    expect((choice.componentInstance.options() as { id: string }[]).map((option) => option.id)).toEqual([
      'ref:1',
      'num',
      'date',
      'id',
      'text',
      'skip',
    ]);
    choice.triggerEventHandler('valueChange', 'text');
    fixture.detectChanges();
    byTestId(fixture, 'sbp-cols-bulk-apply')?.click();
    await settle(fixture);

    expect(api.changeColumns).toHaveBeenCalledWith(7, [
      { letters: 'A', hidden: false, role: 'text' },
      { letters: 'B', hidden: false, role: 'text' },
    ]);
  });

  it('leaves only the marked columns loaded and takes the marks away', async () => {
    const { fixture, api } = await render();

    mark(fixture, 'A').triggerEventHandler('smtCheckedChange', true);
    fixture.detectChanges();
    byTestId(fixture, 'sbp-cols-bulk-others')?.click();
    await settle(fixture);
    expect(api.changeColumns).toHaveBeenCalledWith(7, [{ letters: 'B', hidden: true }]);

    byTestId(fixture, 'sbp-cols-bulk-clear')?.click();
    fixture.detectChanges();
    expect(byTestId(fixture, 'sbp-cols-bulk')).toBeNull();
  });

  it('folds the columns that are not loaded away and back', async () => {
    const { fixture } = await render();

    byTestId(fixture, 'sbp-cols-fold')?.click();
    await settle(fixture);
    expect(allByTestId(fixture, 'sbp-cols-row').map((item) => item.dataset['letters'])).toEqual(['A', 'B']);
    expect(textOf(byTestId(fixture, 'sbp-cols-fold'))).toContain('показать');

    byTestId(fixture, 'sbp-cols-fold')?.click();
    await settle(fixture);
    expect(allByTestId(fixture, 'sbp-cols-row').length).toBe(3);
  });

  it('says in one line under the table how many rows the sheet has, and forgets the changes of a person', async () => {
    const { fixture, api } = await render(aColumnsView({ changed: true, dataRows: 32 }));

    expect(textOf(byTestId(fixture, 'sbp-cols-rows'))).toBe('строк с данными: 32, из них итогов: 0');
    byTestId(fixture, 'sbp-cols-reset')?.click();
    await settle(fixture);
    expect(api.resetColumns).toHaveBeenCalledWith(7);
  });

  it('still draws a conflict an older server names, and lets a person go on: one name is one field', async () => {
    const view = aColumnsView({
      columns: [aLoadColumn('A', 'ref:1'), aLoadColumn('C', 'ref:1')],
      conflicts: [{ books: [1], letters: ['A', 'C'] }],
    });
    const { fixture, drawer, ready } = await render(view);

    expect(textOf(byTestId(fixture, 'sbp-cols-conflict'))).toContain('Колонки A, C');
    expect(allByTestId(fixture, 'sbp-cols-same-role').length).toBe(2);
    expect(ready).toEqual([true]);

    byTestId(fixture, 'sbp-cols-conflict-open')?.click();
    expect(drawer.open.mock.calls[0][1].data.letters()).toBe('C');
  });

  it('shows the refusal of the server in an alert of the kit and has the fields of the panel drawn anew', async () => {
    const { fixture, api, drawer } = await render();
    api.changeColumns.mockReturnValueOnce(throwError(() => ({ status: 422, detail: 'Так нельзя' })));
    row(fixture, 'A')?.querySelector<HTMLElement>('[data-testid="sbp-cols-setup"]')?.click();
    const data = drawer.open.mock.calls[0][1].data;
    const before = data.redraw();

    data.change([{ letters: 'A', req: false }]);
    await settle(fixture);

    expect(byTestId(fixture, 'sbp-cols-errors')?.tagName).toBe('SMT-ALERT');
    expect(textOf(byTestId(fixture, 'sbp-cols-errors'))).toContain('Так нельзя');
    expect(data.errors()).toEqual(['Так нельзя']);
    expect(data.redraw()).toBe(before + 1);
    expect(allByTestId(fixture, 'sbp-cols-row').length).toBe(3);
  });

  it('closes the side panel when the step is left', async () => {
    const { fixture, panel } = await render();

    row(fixture, 'A')?.querySelector<HTMLElement>('[data-testid="sbp-cols-setup"]')?.click();
    fixture.destroy();

    expect(panel.close).toHaveBeenCalled();
  });
});
