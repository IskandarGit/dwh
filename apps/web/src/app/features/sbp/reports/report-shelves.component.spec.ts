import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { afterEach, describe, expect, it } from 'vitest';
import { I18nService } from '@core/services/i18n.service';
import { SMTMenuItem } from '@shared/ui-kit/components/dropdown-button';
import { allByTestId, byTestId, settle, textOf } from '../sbp-testing';
import { SbpDrop, SbpReorder, SbpReportShelvesComponent } from './report-shelves.component';
import { SbpReportDrag } from './sbp-report-drag';
import { SbpSelected } from './sbp-report-state';
import { SbpReportSpec } from './sbp-reports.api';
import { aField, aScreen, aSpec } from './sbp-reports-testing';

const word = (key: string, args?: Record<string, string | number>) => TestBed.inject(I18nService).translate(key, args);

async function render(selected: SbpSelected | null = null) {
  TestBed.configureTestingModule({ imports: [SbpReportShelvesComponent], providers: [SbpReportDrag] });
  const fixture = TestBed.createComponent(SbpReportShelvesComponent);
  fixture.componentRef.setInput('spec', aSpec());
  fixture.componentRef.setInput('shelves', aScreen().shelves);
  fixture.componentRef.setInput('selected', selected);
  const seen = {
    setup: [] as SbpSelected[],
    remove: [] as SbpSelected[],
    reorder: [] as SbpReorder[],
    dropped: [] as SbpDrop[],
    subRows: [] as boolean[],
    subCols: [] as boolean[],
  };
  const shelves = fixture.componentInstance;
  shelves.setup.subscribe((chip) => seen.setup.push(chip));
  shelves.remove.subscribe((chip) => seen.remove.push(chip));
  shelves.reorder.subscribe((change) => seen.reorder.push(change));
  shelves.dropped.subscribe((drop) => seen.dropped.push(drop));
  shelves.subRows.subscribe((on) => seen.subRows.push(on));
  shelves.subCols.subscribe((on) => seen.subCols.push(on));
  await settle(fixture);
  return { fixture, seen, drag: fixture.debugElement.injector.get(SbpReportDrag) };
}

/** The "more" buttons of the chips, in the order of the shelves: rows 1, cols 1, values 3. */
function mores(fixture: ComponentFixture<SbpReportShelvesComponent>) {
  return fixture.debugElement.queryAll(By.css('[data-testid="sbp-rpt-chip-more"]')).map((button) => ({
    button: button.nativeElement as HTMLElement,
    items: () => button.componentInstance.items() as SMTMenuItem[],
    choose: (id: string) => button.triggerEventHandler('itemSelect', id),
  }));
}

describe('SbpReportShelvesComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('shows the four shelves in one strip with no title: the chips in a row, an empty shelf with a short hint', async () => {
    const { fixture } = await render();

    const names = (shelf: string) =>
      [...byTestId(fixture, 'sbp-rpt-shelf-' + shelf)!.querySelectorAll('[data-testid="sbp-rpt-chip-name"]')].map(
        (name) => textOf(name),
      );
    expect(names('rows')).toEqual(['District']);
    expect(names('cols')).toEqual(['Period']);
    expect(names('values')).toEqual(['Plan', 'Fact', 'Fact / Plan, %']);
    const strip = byTestId(fixture, 'sbp-rpt-layout')!;
    expect(strip.classList.contains('sbp-rpt-strip')).toBe(true);
    expect(strip.getAttribute('aria-label')).toBe(word('sbp.reports.ui.layout'));
    expect(strip.querySelector('h2')).toBeNull();
    expect(fixture.nativeElement.querySelectorAll('smt-sortable-list').length).toBe(0);
    expect(textOf(byTestId(fixture, 'sbp-rpt-shelf-filters')?.querySelector('.sbp-rpt-shelf__empty'))).toBe(
      word('sbp.reports.ui.shelf.drop_here'),
    );
    expect(textOf(byTestId(fixture, 'sbp-rpt-chip-hint'))).toBe('· by months');
  });

  it('makes a chip of its name and one quiet "more" button of the kit, and nothing else', async () => {
    const { fixture } = await render();

    for (const chip of allByTestId(fixture, 'sbp-rpt-chip')) {
      expect([...chip.children].map((node) => node.getAttribute('data-testid'))).toEqual([
        'sbp-rpt-chip-setup',
        'sbp-rpt-chip-more',
      ]);
    }
    for (const more of mores(fixture)) {
      expect(more.button.tagName).toBe('SMT-DROPDOWN-BUTTON');
      const trigger = more.button.querySelector('button')!;
      expect(trigger.classList.contains('smt-dropdown-button__trigger--icon')).toBe(true);
      expect(trigger.getAttribute('aria-label')).toBeTruthy();
      expect(more.items().map((item) => item.id)).toEqual(['up', 'down', 'remove']);
    }
    expect(mores(fixture)[1].button.querySelector('button')!.getAttribute('aria-label')).toBe(
      word('sbp.reports.ui.chip_more', { name: 'Period' }),
    );
  });

  it('opens the setting of a chip by its name', async () => {
    const { fixture, seen } = await render({ shelf: 'values', i: 1 });

    const setups = allByTestId(fixture, 'sbp-rpt-chip-setup');
    expect(setups.every((button) => button.classList.contains('smt-button--ghost'))).toBe(true);
    // rows 1, cols 1, values 3: the second value is the fourth chip.
    expect(setups.map((button) => button.getAttribute('aria-pressed'))).toEqual([
      'false',
      'false',
      'false',
      'true',
      'false',
    ]);
    expect(setups[0].getAttribute('title')).toBe(word('sbp.reports.ui.setup_named', { name: 'District' }));
    expect(allByTestId(fixture, 'sbp-rpt-chip')[3].classList.contains('sbp-rpt-chip--open')).toBe(true);
    setups[0].click();

    expect(seen.setup).toEqual([{ shelf: 'rows', i: 0 }]);
  });

  it('moves a chip up or down its shelf and takes it off from the "more" menu', async () => {
    const { fixture, seen } = await render();
    const [rows, , first, , last] = mores(fixture);

    expect(rows.items().map((item) => !!item.disabled)).toEqual([true, true, false]);
    expect(first.items().map((item) => !!item.disabled)).toEqual([true, false, false]);
    expect(last.items().map((item) => !!item.disabled)).toEqual([false, true, false]);

    first.choose('down');
    last.choose('up');
    // A chip at the edge of its shelf has nowhere to go.
    first.choose('up');
    last.choose('down');
    first.choose('remove');

    expect(seen.reorder).toEqual([
      { shelf: 'values', order: [1, 0, 2] },
      { shelf: 'values', order: [0, 2, 1] },
    ]);
    expect(seen.remove).toEqual([{ shelf: 'values', i: 0 }]);
  });

  it('takes on a shelf what this screen drags, and nothing else', async () => {
    const { fixture, seen, drag } = await render();
    const shelf = byTestId(fixture, 'sbp-rpt-shelf-filters')!;

    shelf.dispatchEvent(new Event('drop', { bubbles: true, cancelable: true }));
    expect(seen.dropped).toEqual([]);

    const field = aField({ dim: '2', name: 'Bank' });
    drag.start(new Event('dragstart') as DragEvent, { field });
    shelf.dispatchEvent(new Event('dragover', { bubbles: true, cancelable: true }));
    await settle(fixture);
    expect(shelf.classList.contains('sbp-rpt-shelf--over')).toBe(true);
    shelf.dispatchEvent(new Event('drop', { bubbles: true, cancelable: true }));

    expect(seen.dropped).toEqual([{ shelf: 'filters', dragged: { field }, pos: undefined }]);
    expect(drag.current()).toBeNull();
  });

  it('puts a chip dropped on another chip of its shelf at the place of that chip', async () => {
    const { fixture, seen, drag } = await render();
    const chips = allByTestId(fixture, 'sbp-rpt-chip');

    // rows 1, cols 1, values 3: the last value is dropped on the name of the first one.
    drag.start(new Event('dragstart') as DragEvent, { shelf: 'values', i: 2 });
    chips[2]
      .querySelector('[data-testid="sbp-rpt-chip-name"]')!
      .dispatchEvent(new Event('drop', { bubbles: true, cancelable: true }));

    expect(seen.dropped).toEqual([{ shelf: 'values', dragged: { shelf: 'values', i: 2 }, pos: 0 }]);
  });

  it('lights, while something is dragged, the shelves that would take it, and none when the drag is over', async () => {
    const { fixture, drag } = await render();
    const lit = async () => {
      await settle(fixture);
      return ['rows', 'cols', 'values', 'filters'].filter((shelf) =>
        byTestId(fixture, 'sbp-rpt-shelf-' + shelf)!.classList.contains('sbp-rpt-shelf--ready'),
      );
    };
    const start = (dragged: Parameters<SbpReportDrag['start']>[1]) =>
      drag.start(new Event('dragstart') as DragEvent, dragged);

    expect(await lit()).toEqual([]);
    start({ field: aField({ dim: '2', name: 'Bank' }) });
    expect(await lit()).toEqual(['rows', 'cols', 'values', 'filters']);
    start({ field: aField({ t: 'measure', dim: null, name: 'Plan' }) });
    expect(await lit()).toEqual(['values']);
    start({ field: aField({ t: 'period', dim: null, name: 'Period' }) });
    expect(await lit()).toEqual(['rows', 'cols', 'filters']);
    start({ shelf: 'values', i: 0 });
    expect(await lit()).toEqual(['values']);
    start({ shelf: 'rows', i: 0 });
    expect(await lit()).toEqual(['rows', 'cols', 'filters']);
    drag.end();
    expect(await lit()).toEqual([]);
  });

  it('does not take on a shelf what may not lie on it', async () => {
    const { fixture, seen, drag } = await render();
    const rows = byTestId(fixture, 'sbp-rpt-shelf-rows')!;

    drag.start(new Event('dragstart') as DragEvent, { field: aField({ t: 'measure', dim: null, name: 'Plan' }) });
    const over = new Event('dragover', { bubbles: true, cancelable: true });
    rows.dispatchEvent(over);
    await settle(fixture);
    expect(over.defaultPrevented).toBe(false);
    expect(rows.classList.contains('sbp-rpt-shelf--over')).toBe(false);
    rows.dispatchEvent(new Event('drop', { bubbles: true, cancelable: true }));

    expect(seen.dropped).toEqual([]);
    expect(drag.current()).toBeNull();
  });

  it('starts the drag of a chip with its shelf and its place', async () => {
    const { fixture, drag } = await render();

    allByTestId(fixture, 'sbp-rpt-chip')[1].dispatchEvent(new Event('dragstart'));

    expect(drag.current()).toEqual({ shelf: 'cols', i: 0 });
  });

  it('switches the totals from one quiet menu at the end of the strip, each ticked while it is on', async () => {
    const { fixture, seen } = await render();
    const spec = aSpec();
    const tick = (on: boolean) => (on ? 'check_box' : 'check_box_outline_blank');

    const totals = fixture.debugElement.query(By.css('[data-testid="sbp-rpt-totals"]'));
    expect(totals.nativeElement.tagName).toBe('SMT-DROPDOWN-BUTTON');
    expect(totals.nativeElement.closest('.sbp-rpt-strip__end')).not.toBeNull();
    expect(textOf(totals.nativeElement.querySelector('.smt-dropdown-button__label'))).toBe(
      word('sbp.reports.ui.totals'),
    );
    expect(totals.componentInstance.items()).toEqual([
      { id: 'rows', label: word('sbp.reports.ui.sub_rows'), icon: tick(spec.subRows) },
      { id: 'cols', label: word('sbp.reports.ui.sub_cols'), icon: tick(spec.subCols) },
      { id: 'all', label: word('sbp.reports.ui.all_rows'), icon: tick(false) },
    ]);
    expect(fixture.nativeElement.querySelector('[smt-checkbox]')).toBeNull();

    totals.triggerEventHandler('itemSelect', 'rows');
    totals.triggerEventHandler('itemSelect', 'cols');

    expect(seen.subRows).toEqual([!spec.subRows]);
    expect(seen.subCols).toEqual([!spec.subCols]);
  });

  it('asks for every row of the reference book from the same menu, and ticks it while the report shows them', async () => {
    const { fixture } = await render();
    const asked: SbpReportSpec[] = [];
    fixture.componentInstance.respec.subscribe((spec) => asked.push(spec));
    const totals = fixture.debugElement.query(By.css('[data-testid="sbp-rpt-totals"]'));

    totals.triggerEventHandler('itemSelect', 'all');
    expect(asked[0].allRows).toBe(true);
    expect(asked[0].values).toEqual(aSpec().values);

    fixture.componentRef.setInput('spec', aSpec({ allRows: true }));
    await settle(fixture);
    expect((totals.componentInstance.items() as { id: string; icon: string }[])[2].icon).toBe('check_box');
    totals.triggerEventHandler('itemSelect', 'all');
    expect(asked[1].allRows).toBe(false);

    // A report with no value yet counts the rows of data, so the list of the book is drawn at once.
    fixture.componentRef.setInput('spec', aSpec({ values: [] }));
    await settle(fixture);
    totals.triggerEventHandler('itemSelect', 'all');
    expect(asked[2].allRows).toBe(true);
    expect(asked[2].values).toEqual([{ t: 'level', dim: '5', agg: 'count' }]);
  });
});
