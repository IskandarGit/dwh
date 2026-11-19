import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { afterEach, describe, expect, it } from 'vitest';
import { SMTTooltipDirective } from '@shared/ui-kit/directives/tooltip/tooltip.directive';
import { SbpMeasureLine, SbpMeasureOption } from '../sbp-loads.api';
import { aCard, aColumnsView, allByTestId, byTestId, settle, textOf } from '../sbp-testing';
import { SbpMeasurePick, SbpMeasuresComponent } from './measures.component';
import { SBP_MEASURE_AS_HEADER, measureChoice, measureChoices, measuresMatter, measuresOf } from './sbp-measures';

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

async function render(lines: SbpMeasureLine[]) {
  TestBed.configureTestingModule({ imports: [SbpMeasuresComponent] });
  const fixture = TestBed.createComponent(SbpMeasuresComponent);
  fixture.componentRef.setInput('lines', lines);
  fixture.componentRef.setInput('options', OPTIONS);
  const picks: SbpMeasurePick[] = [];
  fixture.componentInstance.pick.subscribe((pick) => picks.push(pick));
  await settle(fixture);
  return { fixture, picks };
}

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

  it('takes the measures from the columns of a load being set up and from the card of a loaded one', () => {
    const lines = [line()];

    expect(measuresOf(aColumnsView({ measures: lines, measureOptions: OPTIONS }))).toEqual({ lines, options: OPTIONS });
    expect(measuresOf(aCard({ measures: lines, measureOptions: OPTIONS }))).toEqual({ lines, options: OPTIONS });
  });

  it('draws a field of the kit per measure, named by the header, with a select and no title of its own', async () => {
    const { fixture, picks } = await render([
      line(),
      line({ letters: 'P', header: 'TEST plan', name: 'TEST plan', alone: false }),
    ]);

    const fields = allByTestId(fixture, 'sbp-measure');
    expect(fields.map((field) => field.tagName)).toEqual(['SMT-CONTROL', 'SMT-CONTROL']);
    expect(textOf(fields[0].querySelector('.smt-control__label'))).toBe('Числа «TEST sum» в отчётах');
    expect((fixture.nativeElement as HTMLElement).querySelectorAll('select, h3').length).toBe(0);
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
  });

  it('keeps the long explanation in the sign at the label and marks there a measure that stands apart', async () => {
    const { fixture } = await render([line(), line({ letters: 'P', header: 'TEST docs', id: true, alone: false })]);
    const tips = (testId: string): string[] =>
      fixture.debugElement
        .queryAll(By.css(`[data-testid="${testId}"]`))
        .map((sign) => sign.injector.get(SMTTooltipDirective).text());

    const hints = tips('sbp-measure-hint');
    expect(hints[0]).toContain('Под этим названием числа колонок «TEST sum» (колонок: 12) стоят в «Отчётах»');
    expect(hints[1]).toContain('номера документов колонок «TEST docs» (колонок: 12)');
    expect(allByTestId(fixture, 'sbp-measure-hint')[0].getAttribute('aria-label')).toBe(hints[0]);
    // The text itself is not on the screen: only its sign is.
    expect(textOf(fixture.nativeElement as HTMLElement)).not.toContain('Под этим названием');
    const alone = allByTestId(fixture, 'sbp-measure-alone');
    expect(alone.length).toBe(1);
    expect(alone[0].tagName).toBe('SMT-TAG');
    expect(textOf(alone[0])).toBe('отдельный');
    expect(tips('sbp-measure-alone')[0]).toContain('в других загруженных файлах такого показателя нет');
    // The sign and the mark stand on the line of the label, the list under them.
    const field = allByTestId(fixture, 'sbp-measure')[0];
    expect(field.classList.contains('sbp-labelled')).toBe(true);
    expect(alone[0].closest('.sbp-labelled__extra')).not.toBeNull();
    expect(byTestId(fixture, 'sbp-measure-choice')?.classList.contains('sbp-labelled__field')).toBe(true);
  });

  it('returns to the measure of the header, and only names the measure for a person who may not choose', async () => {
    const { fixture, picks } = await render([line({ name: 'TEST plan', alone: false })]);

    const chosen = fixture.debugElement.query(By.css('[data-testid="sbp-measure-choice"]'));
    expect(chosen.componentInstance.value()).toBe('TEST plan');
    chosen.triggerEventHandler('valueChange', SBP_MEASURE_AS_HEADER);
    expect(picks).toEqual([{ letters: 'C', measure: '' }]);

    fixture.componentRef.setInput('editable', false);
    await settle(fixture);
    expect(byTestId(fixture, 'sbp-measure-choice')).toBeNull();
    expect(textOf(byTestId(fixture, 'sbp-measure-name'))).toBe('TEST plan');
  });
});
