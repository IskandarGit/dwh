import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { afterEach, describe, expect, it } from 'vitest';
import { allByTestId, byTestId, settle, textOf } from '../sbp-testing';
import { SbpDrop, SbpReorder, SbpReportShelvesComponent } from './report-shelves.component';
import { SbpReportDrag } from './sbp-report-drag';
import { SbpSelected } from './sbp-report-state';
import { aField, aScreen, aSpec } from './sbp-reports-testing';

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
  };
  const shelves = fixture.componentInstance;
  shelves.setup.subscribe((chip) => seen.setup.push(chip));
  shelves.remove.subscribe((chip) => seen.remove.push(chip));
  shelves.reorder.subscribe((change) => seen.reorder.push(change));
  shelves.dropped.subscribe((drop) => seen.dropped.push(drop));
  shelves.subRows.subscribe((on) => seen.subRows.push(on));
  await settle(fixture);
  return { fixture, seen, drag: fixture.debugElement.injector.get(SbpReportDrag) };
}

describe('SbpReportShelvesComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('shows the four shelves: the chips in sortable lists of the kit, an empty shelf with a hint', async () => {
    const { fixture } = await render();

    const names = (shelf: string) =>
      [...byTestId(fixture, 'sbp-rpt-shelf-' + shelf)!.querySelectorAll('[data-testid="sbp-rpt-chip-name"]')].map(
        (name) => textOf(name),
      );
    expect(names('rows')).toEqual(['District']);
    expect(names('cols')).toEqual(['Period']);
    expect(names('values')).toEqual(['Plan', 'Fact', 'Fact / Plan, %']);
    expect(fixture.nativeElement.querySelectorAll('smt-sortable-list').length).toBe(3);
    expect(byTestId(fixture, 'sbp-rpt-shelf-filters')?.querySelector('.sbp-rpt-shelf__empty')).not.toBeNull();
    expect(textOf(byTestId(fixture, 'sbp-rpt-chip-hint'))).toBe('· by months');
  });

  it('opens the setting of a chip and takes a chip off by buttons of the kit', async () => {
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
    setups[0].click();
    allByTestId(fixture, 'sbp-rpt-chip-remove')[2].click();

    expect(seen.setup).toEqual([{ shelf: 'rows', i: 0 }]);
    expect(seen.remove).toEqual([{ shelf: 'values', i: 0 }]);
    expect(allByTestId(fixture, 'sbp-rpt-chip-remove')[0].getAttribute('aria-label')).toBeTruthy();
  });

  it('gives the new order of a shelf when a chip is moved by the "down" button of the list', async () => {
    const { fixture, seen } = await render();

    const down = byTestId(fixture, 'sbp-rpt-shelf-values')!.querySelector<HTMLButtonElement>('[data-move="1"]')!;
    down.click();
    await settle(fixture);

    expect(seen.reorder).toEqual([{ shelf: 'values', order: [1, 0, 2] }]);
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

  it('switches the subtotals by checkboxes of the kit', async () => {
    const { fixture, seen } = await render();

    expect(byTestId(fixture, 'sbp-rpt-sub-rows')!.hasAttribute('smt-checkbox')).toBe(true);
    fixture.debugElement
      .query(By.css('[data-testid="sbp-rpt-sub-rows"]'))
      .triggerEventHandler('smtCheckedChange', false);

    expect(seen.subRows).toEqual([false]);
  });
});
