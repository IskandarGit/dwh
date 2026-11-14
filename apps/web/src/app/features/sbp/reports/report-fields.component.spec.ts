import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it } from 'vitest';
import { allByTestId, byTestId, settle, textOf } from '../sbp-testing';
import { SbpFieldPut, SbpReportFieldsComponent } from './report-fields.component';
import { SbpReportDrag } from './sbp-report-drag';
import { SbpFieldView } from './sbp-reports.api';
import { aField } from './sbp-reports-testing';

const FIELDS: SbpFieldView[] = [
  aField({ dim: '5', name: 'District', roleText: 'to', on: ['rows'] }),
  aField({ dim: '5:9', name: 'from', sub: true }),
  aField({ t: 'period', dim: null, name: 'Period' }),
  aField({ t: 'measure', dim: null, name: 'Plan', on: ['values'] }),
  aField({ t: 'measure', dim: null, name: 'Contract', id: true }),
];

async function render(fields = FIELDS, canRatio = false) {
  TestBed.configureTestingModule({ imports: [SbpReportFieldsComponent], providers: [SbpReportDrag] });
  const fixture = TestBed.createComponent(SbpReportFieldsComponent);
  fixture.componentRef.setInput('fields', fields);
  fixture.componentRef.setInput('canRatio', canRatio);
  const puts: SbpFieldPut[] = [];
  let ratios = 0;
  fixture.componentInstance.put.subscribe((put) => puts.push(put));
  fixture.componentInstance.ratio.subscribe(() => ratios++);
  await settle(fixture);
  return { fixture, puts, ratios: () => ratios };
}

describe('SbpReportFieldsComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('lists the cuts with the period and, apart, the measures; a role of a book stands under its book', async () => {
    const { fixture } = await render();

    const dims = byTestId(fixture, 'sbp-rpt-dims')!;
    expect([...dims.querySelectorAll('.sbp-rpt-field__name')].map((name) => textOf(name))).toEqual([
      'District',
      '· from',
      'Period',
    ]);
    expect(dims.querySelector('.sbp-rpt-field--sub')?.getAttribute('data-field')).toBe('5:9');
    expect(textOf(byTestId(fixture, 'sbp-rpt-field-role'))).toBe('· to');
    expect(byTestId(fixture, 'sbp-rpt-measures')!.querySelectorAll('[data-testid="sbp-rpt-field"]').length).toBe(2);
  });

  it('draws every "put on a shelf" action as a button of the kit and tells where a field lies', async () => {
    const { fixture } = await render();

    for (const id of ['sbp-rpt-to-rows', 'sbp-rpt-to-cols', 'sbp-rpt-to-filters', 'sbp-rpt-to-values']) {
      for (const button of allByTestId(fixture, id)) {
        expect(button.tagName).toBe('BUTTON');
        expect(button.classList.contains('smt-button--ghost')).toBe(true);
      }
    }
    expect(allByTestId(fixture, 'sbp-rpt-field-where').length).toBe(2);
    expect(byTestId(fixture, 'sbp-rpt-search')?.closest('smt-input')).not.toBeNull();
  });

  it('asks a field onto the shelf of the button pressed', async () => {
    const { fixture, puts } = await render();

    allByTestId(fixture, 'sbp-rpt-to-cols')[2].click();
    byTestId(fixture, 'sbp-rpt-measures')!.querySelector<HTMLElement>('[data-testid="sbp-rpt-to-values"]')!.click();

    expect(puts.map((put) => [put.field.name, put.shelf])).toEqual([
      ['Period', 'cols'],
      ['Plan', 'values'],
    ]);
  });

  it('offers a ratio only when two values can be divided', async () => {
    const off = await render(FIELDS, false);
    expect((byTestId(off.fixture, 'sbp-rpt-ratio') as HTMLButtonElement).disabled).toBe(true);
    TestBed.resetTestingModule();

    const on = await render(FIELDS, true);
    byTestId(on.fixture, 'sbp-rpt-ratio')!.click();
    expect(on.ratios()).toBe(1);
  });

  it('says so when there is nothing to make a report of', async () => {
    const { fixture } = await render([]);
    fixture.componentRef.setInput('hasLoads', false);
    await settle(fixture);

    expect(byTestId(fixture, 'sbp-rpt-dims-empty')).not.toBeNull();
    expect(allByTestId(fixture, 'sbp-rpt-field').length).toBe(0);
  });

  it('remembers the field a drag starts with', async () => {
    const { fixture } = await render();
    const drag = fixture.debugElement.injector.get(SbpReportDrag);

    allByTestId(fixture, 'sbp-rpt-field')[0].dispatchEvent(new Event('dragstart'));
    expect(drag.current()).toEqual({ field: FIELDS[0] });
    allByTestId(fixture, 'sbp-rpt-field')[0].dispatchEvent(new Event('dragend'));
    expect(drag.current()).toBeNull();
  });
});
