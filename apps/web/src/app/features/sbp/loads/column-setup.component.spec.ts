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
    for (const id of ['sbp-cols-what', 'sbp-cols-by']) {
      expect(field(id).name).toBe('smt-select');
      expect((field(id).nativeElement as HTMLElement).closest('smt-control')).not.toBeNull();
    }
    expect(field('sbp-cols-what').componentInstance.value()).toBe('ref:1');
    const name = byTestId(fixture, 'sbp-cols-field') as HTMLInputElement;
    expect(name.value).toBe('TEST borrower');
    expect(textOf(name.closest('smt-control'))).toContain('Название поля в отчёте');
    // One name for a column: a link has the name of its field and no other.
    expect(byTestId(fixture, 'sbp-cols-name')).toBeNull();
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
    expect(textOf(byTestId(fixture, 'sbp-cols-empty-count'))).toBe('пустых: 3');
    expect(byTestId(fixture, 'sbp-cols-req')).toBeNull();
    expect(byTestId(fixture, 'sbp-cols-unit')).toBeNull();
  });

  it('asks one thing of an empty cell: one choice of three, "load the row" first and chosen for a new file', async () => {
    const view = aColumnsView({ columns: [aLoadColumn('A', 'ref:1'), aLoadColumn('B', 'text')], books: BOOKS });
    const { fixture, changes, field } = await render(view, 'A');

    const mode = field('sbp-cols-empty-mode');
    expect(mode.name).toBe('smt-radio-group');
    expect(
      (mode.componentInstance.options() as { value: string; label: string; hint?: string }[]).map((option) => [
        option.value,
        option.label,
        option.hint,
      ]),
    ).toEqual([
      ['load', 'Загрузить строку', undefined],
      ['skip', 'Не загружать строку', undefined],
      ['spare', 'Взять значение из другой колонки', undefined],
    ]);
    expect(mode.componentInstance.value()).toBe('load');
    // Nothing is explained under the items: only a sign at "load the row", and it is no part of the choice.
    const help = byTestId(fixture, 'sbp-cols-empty-help') as HTMLElement;
    expect(help.getAttribute('aria-label')).toBe('В отчёте строка будет в «(пусто)»');
    expect(help.closest('smt-radio-group')).toBeNull();
    help.click();
    expect(changes).toEqual([]);
    // The two fields of the third item are there only when it is chosen.
    expect(byTestId(fixture, 'sbp-cols-backup')).toBeNull();
    expect(byTestId(fixture, 'sbp-cols-spare-by')).toBeNull();

    mode.triggerEventHandler('valueChange', 'load');
    mode.triggerEventHandler('valueChange', 'skip');
    mode.triggerEventHandler('valueChange', 'spare');
    expect(changes).toEqual([[{ letters: 'A', empty: 'skip' }], [{ letters: 'A', empty: 'spare' }]]);
  });

  it('shows at the third item the spare column of the file and the field of the book its value is looked for by', async () => {
    const view = aColumnsView({
      columns: [
        aLoadColumn('A', 'ref:1', { empty: 'spare', fb: 'D' }),
        aLoadColumn('B', 'num'),
        aLoadColumn('C', 'text', { hidden: true }),
        aLoadColumn('D', 'text', { fileName: 'TEST name', name: 'Renamed' }),
        aLoadColumn('E', 'calc'),
      ],
      books: BOOKS,
      empty: { A: 2 },
    });
    const { fixture, changes, field } = await render(view, 'A');

    expect(field('sbp-cols-empty-mode').componentInstance.value()).toBe('spare');
    // Any loaded column but the column itself, with no look at its values; the column itself is not named again.
    expect(
      (field('sbp-cols-backup').componentInstance.options() as { id: string; label: string }[]).map((option) => [
        option.id,
        option.label,
      ]),
    ).toEqual([
      ['B', 'B — Column B'],
      ['D', 'D — TEST name'],
    ]);
    expect(field('sbp-cols-backup').componentInstance.value()).toBe('D');
    expect(field('sbp-cols-backup').componentInstance.placeholder()).toBe('Выберите колонку');
    const by = field('sbp-cols-spare-by');
    expect(textOf((by.nativeElement as HTMLElement).closest('smt-control'))).toContain(
      'Искать в справочнике «District» по',
    );
    expect(
      (by.componentInstance.options() as { id: string; label: string }[]).map((option) => [option.id, option.label]),
    ).toEqual([
      ['code', 'основному коду'],
      ['kind:33', 'коду «Код (4 знака)»'],
      ['name', 'названию'],
      ['any', 'коду или названию'],
    ]);
    expect(by.componentInstance.value()).toBe('any');
    expect(textOf(byTestId(fixture, 'sbp-cols-empty-count'))).toBe('пустых: 2');

    field('sbp-cols-backup').triggerEventHandler('valueChange', 'B');
    by.triggerEventHandler('valueChange', 'name');
    by.triggerEventHandler('valueChange', 'any');
    expect(changes).toEqual([[{ letters: 'A', fb: 'B' }], [{ letters: 'A', fbBy: 'name' }]]);
  });

  it('reads the choice of a column kept before it was there from its older settings', async () => {
    const kept = (patch: object) => aLoadColumn('A', 'ref:2', { empty: null, ...patch });
    const mode = async (patch: object) => {
      TestBed.resetTestingModule();
      const { field } = await render(
        aColumnsView({ columns: [kept(patch), aLoadColumn('B', 'text')], books: BOOKS }),
        'A',
      );
      return field('sbp-cols-empty-mode').componentInstance.value();
    };

    expect(await mode({ req: true })).toBe('skip');
    expect(await mode({ req: false })).toBe('load');
    expect(await mode({ req: false, fb: 'B' })).toBe('spare');
    expect(await mode({ req: true, fb: 'B' })).toBe('spare');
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
    field('sbp-cols-empty-mode').triggerEventHandler('valueChange', 'skip');

    expect(changes).toEqual([
      [{ letters: 'A', hidden: true }],
      [{ letters: 'A', field: 'TEST issued' }],
      [{ letters: 'A', by: 'code', kind: '' }],
      [{ letters: 'A', by: 'name' }],
      [{ letters: 'A', empty: 'skip' }],
    ]);
  });

  it('gives any other column the same one name, its own; a column that is not loaded has none to give', async () => {
    const view = aColumnsView({
      columns: [aLoadColumn('B', 'num', { name: 'TEST sum' }), aLoadColumn('C', 'text', { hidden: true })],
    });
    const { fixture, changes, state } = await render(view, 'B');

    const name = byTestId(fixture, 'sbp-cols-name') as HTMLInputElement;
    expect(textOf(name.closest('smt-control'))).toContain('Название поля в отчёте');
    expect(textOf(name.closest('smt-control'))).toContain('в файле: Column B');
    expect(byTestId(fixture, 'sbp-cols-field')).toBeNull();
    name.value = 'TEST issued';
    name.dispatchEvent(new Event('change', { bubbles: true }));
    expect(changes).toEqual([[{ letters: 'B', name: 'TEST issued' }]]);

    state.letters.set('C');
    await settle(fixture);
    const off = byTestId(fixture, 'sbp-cols-name') as HTMLInputElement;
    expect(off.disabled).toBe(true);
    expect(off.value).toBe('');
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
    // The choice is there with no empty cell too: the next file of the form may have some.
    expect(field('sbp-cols-empty-mode').componentInstance.value()).toBe('load');
    expect(
      (field('sbp-cols-empty-mode').componentInstance.options() as { value: string }[]).map((option) => option.value),
    ).toEqual(['load', 'skip', 'spare']);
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
