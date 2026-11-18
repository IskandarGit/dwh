import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { of } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { provideRouter } from '@angular/router';
import { SMTModalService } from '@shared/ui-kit/components/modal';
import { SbpLoadsApiService, SbpMeasureLine, SbpMeasureOption } from '../sbp-loads.api';
import { aCard, aColumnsView, aLoadColumn, allByTestId, byTestId, permissions, settle, textOf } from '../sbp-testing';
import { SbpLoadCardComponent } from './load-card.component';
import { SbpMeasurePick, SbpMeasuresComponent } from './measures.component';
import { SBP_MEASURE_AS_HEADER, measureChoice, measureChoices, measuresMatter } from './sbp-measures';
import { SbpUploadColumnsComponent } from './upload-columns.component';

const line = (patch: Partial<SbpMeasureLine> = {}): SbpMeasureLine => ({
  letters: 'C',
  header: 'TEST sum',
  name: 'TEST sum',
  id: false,
  columns: 12,
  alone: true,
  ...patch,
});

const OPTIONS: SbpMeasureOption[] = [
  { name: 'TEST plan', id: false },
  { name: 'TEST contracts', id: true },
  { name: 'test  SUM', id: false },
];

describe('the measures of a sheet', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('offers a line the measures of its kind, other than the one its header names', () => {
    expect(measureChoices(line(), OPTIONS)).toEqual(['TEST plan']);
    expect(measureChoices(line({ id: true }), OPTIONS)).toEqual(['TEST contracts']);
    expect(measureChoice(line(), OPTIONS)).toBe(SBP_MEASURE_AS_HEADER);
    expect(measureChoice(line({ name: 'test PLAN' }), OPTIONS)).toBe('TEST plan');
  });

  it('is worth a place on the screen only when a person has something to choose or to know', () => {
    expect(measuresMatter([], OPTIONS)).toBe(false);
    expect(measuresMatter([line({ alone: false })], [{ name: 'TEST sum', id: false }])).toBe(false);
    expect(measuresMatter([line({ alone: false })], OPTIONS)).toBe(true);
    expect(measuresMatter([line()], [])).toBe(true);
  });

  it('draws a line per measure with a select of the kit and says when the measure stands apart', async () => {
    TestBed.configureTestingModule({ imports: [SbpMeasuresComponent] });
    const fixture = TestBed.createComponent(SbpMeasuresComponent);
    fixture.componentRef.setInput('lines', [
      line(),
      line({ letters: 'P', header: 'TEST plan', name: 'TEST plan', alone: false }),
    ]);
    fixture.componentRef.setInput('options', OPTIONS);
    const picks: SbpMeasurePick[] = [];
    fixture.componentInstance.pick.subscribe((pick) => picks.push(pick));
    await settle(fixture);

    expect(allByTestId(fixture, 'sbp-measure').length).toBe(2);
    expect((fixture.nativeElement as HTMLElement).querySelectorAll('select, label').length).toBe(0);
    const frame = byTestId(fixture, 'sbp-measures');
    expect(frame?.classList.contains('sbp-block')).toBe(true);
    expect(frame?.firstElementChild).toBe(byTestId(fixture, 'sbp-measures-title'));
    expect(byTestId(fixture, 'sbp-measures-title')?.tagName).toBe('H3');
    expect(frame?.getAttribute('aria-labelledby')).toBe(byTestId(fixture, 'sbp-measures-title')?.id);
    expect(textOf(byTestId(fixture, 'sbp-measures-title'))).not.toBe('');
    expect(frame?.lastElementChild).toBe(byTestId(fixture, 'sbp-measures-hint'));
    expect(allByTestId(fixture, 'sbp-measure-alone').length).toBe(1);
    const choice = fixture.debugElement.query(By.css('[data-letters="C"] [data-testid="sbp-measure-choice"]'));
    expect(choice.name).toBe('smt-select');
    expect((choice.componentInstance.options() as { id: string }[]).map((option) => option.id)).toEqual([
      SBP_MEASURE_AS_HEADER,
      'TEST plan',
    ]);
    expect(choice.componentInstance.value()).toBe(SBP_MEASURE_AS_HEADER);

    choice.triggerEventHandler('valueChange', SBP_MEASURE_AS_HEADER);
    choice.triggerEventHandler('valueChange', 'TEST plan');
    expect(picks).toEqual([{ letters: 'C', measure: 'TEST plan' }]);

    fixture.componentRef.setInput('lines', [line({ name: 'TEST plan', alone: false })]);
    await settle(fixture);
    const chosen = fixture.debugElement.query(By.css('[data-testid="sbp-measure-choice"]'));
    expect(chosen.componentInstance.value()).toBe('TEST plan');
    chosen.triggerEventHandler('valueChange', SBP_MEASURE_AS_HEADER);
    expect(picks[1]).toEqual({ letters: 'C', measure: '' });

    fixture.componentRef.setInput('editable', false);
    await settle(fixture);
    expect(byTestId(fixture, 'sbp-measure-choice')).toBeNull();
    expect(textOf(byTestId(fixture, 'sbp-measure-name'))).not.toBe('');
  });

  it('is shown on the step of columns when there is a choice, and a choice changes the columns', async () => {
    const view = aColumnsView({
      columns: [aLoadColumn('A', 'ref:1'), aLoadColumn('C', 'num')],
      measures: [line()],
      measureOptions: OPTIONS,
    });
    const api = {
      columns: vi.fn(() => of(view)),
      changeColumns: vi.fn(() => of(view)),
      resetColumns: vi.fn(() => of(view)),
    };
    TestBed.configureTestingModule({
      imports: [SbpUploadColumnsComponent],
      providers: [{ provide: SbpLoadsApiService, useValue: api }],
    });
    const fixture = TestBed.createComponent(SbpUploadColumnsComponent);
    fixture.componentRef.setInput('loadId', 7);
    await settle(fixture);

    const block = byTestId(fixture, 'sbp-cols-measures');
    const table = byTestId(fixture, 'sbp-cols-table');
    expect(block).not.toBeNull();
    // The block stands above the table of columns: a person sees it without scrolling past the columns.
    expect(block!.compareDocumentPosition(table!) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(
      block!.compareDocumentPosition(byTestId(fixture, 'sbp-cols-counts')!) & Node.DOCUMENT_POSITION_PRECEDING,
    ).toBeTruthy();
    expect(block!.querySelector('[data-testid="sbp-measures-title"]')).not.toBeNull();
    fixture.debugElement
      .query(By.css('[data-testid="sbp-measure-choice"]'))
      .triggerEventHandler('valueChange', 'TEST plan');
    await settle(fixture);
    expect(api.changeColumns).toHaveBeenCalledWith(7, [{ letters: 'C', measure: 'TEST plan' }], undefined);
  });

  it('is not shown on the step of columns when the measures have nothing to be mixed up with', async () => {
    const view = aColumnsView({
      measures: [line({ alone: false })],
      measureOptions: [{ name: 'TEST sum', id: false }],
    });
    const api = { columns: vi.fn(() => of(view)), changeColumns: vi.fn(), resetColumns: vi.fn() };
    TestBed.configureTestingModule({
      imports: [SbpUploadColumnsComponent],
      providers: [{ provide: SbpLoadsApiService, useValue: api }],
    });
    const fixture = TestBed.createComponent(SbpUploadColumnsComponent);
    fixture.componentRef.setInput('loadId', 7);
    await settle(fixture);

    expect(byTestId(fixture, 'sbp-cols-measures')).toBeNull();
  });

  it('changes the measure of a loaded file from its card; a reader only reads it', async () => {
    const card = aCard({ measures: [line({ name: 'TEST plan', alone: false })], measureOptions: OPTIONS });
    const render = async (allowed: boolean) => {
      const api = { card: vi.fn(() => of(card)), setMeasure: vi.fn(() => of(card)) };
      TestBed.configureTestingModule({
        imports: [SbpLoadCardComponent],
        providers: [
          provideRouter([]),
          permissions(allowed),
          { provide: SbpLoadsApiService, useValue: api },
          { provide: SMTModalService, useValue: { confirm: vi.fn(() => of(true)) } },
        ],
      });
      const fixture = TestBed.createComponent(SbpLoadCardComponent);
      fixture.componentRef.setInput('loadId', 7);
      await settle(fixture);
      return { fixture, api };
    };

    const editor = await render(true);
    const block = byTestId(editor.fixture, 'sbp-card-measures');
    expect(block).not.toBeNull();
    // The measures are a block of the card with its own title, not a row among the facts of the load.
    expect(block!.closest('dl')).toBeNull();
    expect(block!.closest('[data-testid="sbp-card"]')).not.toBeNull();
    expect(block!.querySelector('h3[data-testid="sbp-measures-title"]')).not.toBeNull();
    editor.fixture.debugElement
      .query(By.css('[data-testid="sbp-measure-choice"]'))
      .triggerEventHandler('valueChange', SBP_MEASURE_AS_HEADER);
    await settle(editor.fixture);
    expect(editor.api.setMeasure).toHaveBeenCalledWith(7, 'C', '');

    TestBed.resetTestingModule();
    const reader = await render(false);
    expect(byTestId(reader.fixture, 'sbp-measure-choice')).toBeNull();
    expect(textOf(byTestId(reader.fixture, 'sbp-measure-name'))).not.toBe('');
  });
});
