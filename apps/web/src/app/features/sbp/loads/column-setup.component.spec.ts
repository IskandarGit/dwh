import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { SMT_DRAWER_DATA, SMT_DRAWER_REF } from '@shared/ui-kit/components/drawer';
import { SbpColumnChange, SbpColumnsView } from '../sbp-loads.api';
import { aColumnsView, aLoadColumn, byTestId, settle, textOf } from '../sbp-testing';
import { SbpColumnSetupComponent, SbpColumnSetupData } from './column-setup.component';

const BOOKS: SbpColumnsView['books'] = [
  {
    id: 1,
    name: 'District',
    mainRole: 'TEST office',
    rolesOn: true,
    roles: [{ id: 5, name: 'TEST borrower' }],
    family: [1],
    kinds: [{ key: '33', name: 'Код (4 знака)' }],
  },
  { id: 2, name: 'Bank', mainRole: 'Bank', rolesOn: true, roles: [], family: [2], kinds: [] },
];

async function render(view: SbpColumnsView, letters: string, shown?: string[]) {
  const state = {
    view: signal<SbpColumnsView | null>(view),
    letters: signal(letters),
    busy: signal(false),
    errors: signal<string[]>([]),
    redraw: signal(0),
  };
  const changes: SbpColumnChange[][] = [];
  const data: SbpColumnSetupData = {
    ...state,
    shown: signal(shown ? view.columns.filter((column) => shown.includes(column.letters)) : view.columns),
    change: (columns) => changes.push(columns),
  };
  const drawerRef = { close: vi.fn(), afterClosed: vi.fn(), componentInstance: null };
  TestBed.configureTestingModule({
    imports: [SbpColumnSetupComponent],
    providers: [
      { provide: SMT_DRAWER_DATA, useValue: data },
      { provide: SMT_DRAWER_REF, useValue: drawerRef },
    ],
  });
  const fixture = TestBed.createComponent(SbpColumnSetupComponent);
  await settle(fixture);
  const field = (id: string) => fixture.debugElement.query(By.css(`[data-testid="${id}"]`));
  return { fixture, state, changes, drawerRef, field };
}

describe('SbpColumnSetupComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('shows every setting of a link in a field of its own, each under its label', async () => {
    const view = aColumnsView({
      columns: [aLoadColumn('A', 'ref:1:5', { kind: '33' }), aLoadColumn('B', 'num')],
      books: BOOKS,
      empty: { A: 3 },
    });
    const { fixture, field } = await render(view, 'A');

    expect(textOf(byTestId(fixture, 'sbp-col-setup-letters'))).toBe('Колонка A');
    for (const id of ['sbp-cols-what', 'sbp-cols-by', 'sbp-cols-backup']) {
      expect(field(id).name).toBe('smt-select');
      expect((field(id).nativeElement as HTMLElement).closest('smt-control')).not.toBeNull();
    }
    expect(field('sbp-cols-what').componentInstance.value()).toBe('ref:1');
    const name = byTestId(fixture, 'sbp-cols-field') as HTMLInputElement;
    expect(name.value).toBe('TEST borrower');
    expect(textOf(name.closest('smt-control'))).toContain('Название поля в отчёте');
    expect(byTestId(fixture, 'sbp-cols-book-role')).toBeNull();
    expect(
      field('sbp-cols-by')
        .componentInstance.options()
        .map((option: { id: string; label: string }) => [option.id, option.label]),
    ).toEqual([
      ['code', 'по основному коду'],
      ['kind:33', 'по коду «Код (4 знака)»'],
      ['name', 'по названию'],
    ]);
    expect(field('sbp-cols-by').componentInstance.value()).toBe('kind:33');
    expect(textOf(byTestId(fixture, 'sbp-cols-empty'))).toContain('пустых: 3 — строки не загрузятся');
    expect(byTestId(fixture, 'sbp-cols-req')).not.toBeNull();
    expect(byTestId(fixture, 'sbp-cols-unit')).toBeNull();
  });

  it('sends every change of a link to the step that owns the columns', async () => {
    const view = aColumnsView({
      columns: [aLoadColumn('A', 'ref:1', { kind: '33' }), aLoadColumn('B', 'text')],
      books: BOOKS,
      empty: { A: 1 },
    });
    const { fixture, changes, field } = await render(view, 'A');

    field('sbp-cols-what').triggerEventHandler('valueChange', 'skip');
    const fieldName = byTestId(fixture, 'sbp-cols-field') as HTMLInputElement;
    expect(fieldName.value).toBe('TEST office');
    fieldName.value = ' TEST issued ';
    fieldName.dispatchEvent(new Event('change', { bubbles: true }));
    field('sbp-cols-by').triggerEventHandler('valueChange', 'code');
    field('sbp-cols-by').triggerEventHandler('valueChange', 'name');
    field('sbp-cols-backup').triggerEventHandler('valueChange', 'B');
    field('sbp-cols-req').triggerEventHandler('smtCheckedChange', false);
    const name = byTestId(fixture, 'sbp-cols-name') as HTMLInputElement;
    name.value = 'TEST district';
    name.dispatchEvent(new Event('change', { bubbles: true }));

    expect(changes).toEqual([
      [{ letters: 'A', hidden: true }],
      [{ letters: 'A', field: 'TEST issued' }],
      [{ letters: 'A', by: 'code', kind: '' }],
      [{ letters: 'A', by: 'name' }],
      [{ letters: 'A', fb: 'B' }],
      [{ letters: 'A', req: false }],
      [{ letters: 'A', name: 'TEST district' }],
    ]);
  });

  it('offers a plain link the code and the name only, and says there are no empty cells', async () => {
    const view = aColumnsView({ columns: [aLoadColumn('A', 'ref:2')], books: BOOKS });
    const { fixture, field } = await render(view, 'A');

    expect(
      field('sbp-cols-by')
        .componentInstance.options()
        .map((option: { id: string }) => option.id),
    ).toEqual(['code', 'name']);
    expect((byTestId(fixture, 'sbp-cols-field') as HTMLInputElement).placeholder).toBe('Bank');
    expect(byTestId(fixture, 'sbp-cols-backup')).toBeNull();
    expect(textOf(byTestId(fixture, 'sbp-cols-no-empty'))).toBe('пустых ячеек нет');
  });

  it('gives a number its unit and names its measure, with no field of a link', async () => {
    const view = aColumnsView({ columns: [aLoadColumn('B', 'num', { unit: 1000, measure: 'TEST plan' })] });
    const { fixture, changes, field } = await render(view, 'B');

    expect(field('sbp-cols-unit').componentInstance.value()).toBe(1000);
    field('sbp-cols-unit').triggerEventHandler('valueChange', 1);
    expect(changes).toEqual([[{ letters: 'B', unit: 1 }]]);
    expect(textOf(byTestId(fixture, 'sbp-col-setup-measure'))).toContain('TEST plan');
    for (const id of ['sbp-cols-by', 'sbp-cols-req', 'sbp-cols-field']) expect(byTestId(fixture, id)).toBeNull();
  });

  it('lets a person mark a text column as a field of reports; a number has no such mark', async () => {
    const view = aColumnsView({ columns: [aLoadColumn('A', 'text'), aLoadColumn('B', 'num')] });
    const { fixture, changes, field, state } = await render(view, 'A');

    field('sbp-cols-in-reports').triggerEventHandler('smtCheckedChange', true);
    expect(changes).toEqual([[{ letters: 'A', inReports: true }]]);

    state.letters.set('B');
    await settle(fixture);
    expect(byTestId(fixture, 'sbp-cols-in-reports')).toBeNull();
  });

  it('puts the formula of the file before "not loaded" and says how well it fits', async () => {
    const formula = { kind: 'sum' as const, cols: ['A', 'B'], a: null, b: null, pct: false, ok: 9, rows: 10 };
    const view = aColumnsView({ columns: [aLoadColumn('D', 'calc', { formula })] });
    const { fixture, field } = await render(view, 'D');

    const options = field('sbp-cols-what').componentInstance.options() as { id: string }[];
    expect(options.map((option) => option.id).slice(-2)).toEqual(['calc', 'skip']);
    expect(textOf(fixture.nativeElement as HTMLElement)).toContain('сходится в строках: 9 из 10');
  });

  it('tells under the name of the field the names already given at its book', async () => {
    const view = aColumnsView({ columns: [aLoadColumn('A', 'ref:1'), aLoadColumn('C', 'ref:1')], books: BOOKS });
    const { fixture } = await render(view, 'C');

    const control = (byTestId(fixture, 'sbp-cols-field') as HTMLElement).closest('smt-control');
    expect(textOf(control)).toContain('TEST borrower');
    expect(control?.classList.contains('smt-control--invalid')).toBe(false);
  });

  it('walks the columns of the table with "previous" and "next" and closes with "done"', async () => {
    const view = aColumnsView({
      columns: [aLoadColumn('A', 'num'), aLoadColumn('B', 'text'), aLoadColumn('C', 'num')],
    });
    const { fixture, state, drawerRef } = await render(view, 'A');
    const prev = () => byTestId(fixture, 'sbp-col-setup-prev') as HTMLButtonElement;
    const next = () => byTestId(fixture, 'sbp-col-setup-next') as HTMLButtonElement;

    expect(prev().disabled).toBe(true);
    next().click();
    await settle(fixture);
    expect(state.letters()).toBe('B');
    expect(byTestId(fixture, 'sbp-col-setup')?.dataset['letters']).toBe('B');
    next().click();
    await settle(fixture);
    expect(next().disabled).toBe(true);
    prev().click();
    await settle(fixture);
    expect(state.letters()).toBe('B');

    byTestId(fixture, 'sbp-col-setup-done')?.click();
    expect(drawerRef.close).toHaveBeenCalledTimes(1);
  });

  it('shows the refusal of the server and draws the fields anew, so they show what the load holds', async () => {
    const view = aColumnsView({ columns: [aLoadColumn('A', 'ref:2')], books: BOOKS });
    const { fixture, state } = await render(view, 'A');
    const before = byTestId(fixture, 'sbp-cols-what');

    state.errors.set(['Так нельзя']);
    state.redraw.set(1);
    await settle(fixture);

    expect(byTestId(fixture, 'sbp-col-setup-errors')?.tagName).toBe('SMT-ALERT');
    expect(textOf(byTestId(fixture, 'sbp-col-setup-errors'))).toContain('Так нельзя');
    expect(byTestId(fixture, 'sbp-cols-what')).not.toBe(before);
  });

  it('walks all the columns when its own column left the shown ones: the panel is not a dead end', async () => {
    const view = aColumnsView({
      columns: [aLoadColumn('A', 'num'), aLoadColumn('B', 'text', { hidden: true }), aLoadColumn('C', 'num')],
    });
    const { fixture, state } = await render(view, 'B', ['A', 'C']);

    expect((byTestId(fixture, 'sbp-col-setup-prev') as HTMLButtonElement).disabled).toBe(false);
    byTestId(fixture, 'sbp-col-setup-next')?.click();
    await settle(fixture);
    expect(state.letters()).toBe('C');
  });
});
