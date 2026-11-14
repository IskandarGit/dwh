import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it } from 'vitest';
import { SMT_DRAWER_DATA } from '@shared/ui-kit/components/drawer';
import { allByTestId, byTestId, settle, textOf } from '../sbp-testing';
import { SbpExplainData, SbpReportExplainComponent } from './report-explain.component';

const RATIO: SbpExplainData = {
  title: 'North · January 2026',
  text: '75 %',
  view: {
    value: 'Fact / Plan, %',
    parts: [
      {
        name: 'Fact',
        n: 3,
        rows: [
          { file: 'TEST-fact.xlsx', sheet: 'Sheet1', rowNo: 4, col: 'Y Fact', value: 1500.5, text: null },
          { file: 'TEST-fact.xlsx', sheet: 'Sheet1', rowNo: 9, col: 'AH Contract', value: null, text: 'K-17' },
        ],
      },
      { name: 'Plan', n: 1, rows: [{ file: 'TEST-plan.xlsx', sheet: 'Plan', rowNo: 6, col: 'D Plan', value: 2000 }] },
    ],
  },
};

async function render(data: SbpExplainData = RATIO) {
  TestBed.configureTestingModule({
    imports: [SbpReportExplainComponent],
    providers: [{ provide: SMT_DRAWER_DATA, useValue: data }],
  });
  const fixture = TestBed.createComponent(SbpReportExplainComponent);
  await settle(fixture);
  return fixture;
}

describe('SbpReportExplainComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('names the cell, its value and how many rows of data it is counted from', async () => {
    const fixture = await render();

    expect(textOf(byTestId(fixture, 'sbp-rpt-explain-cell'))).toBe('North · January 2026');
    expect(textOf(byTestId(fixture, 'sbp-rpt-explain-value'))).toBe('75 %');
    expect(textOf(byTestId(fixture, 'sbp-rpt-explain-rows'))).toBe('4');
  });

  it('lists both parts of a ratio with the file, the sheet, the row, the column and the value of every entry', async () => {
    const fixture = await render();

    expect(allByTestId(fixture, 'sbp-rpt-explain-part').length).toBe(2);
    const rows = allByTestId(fixture, 'sbp-rpt-explain-row');
    const cells = (row: HTMLElement) => [...row.querySelectorAll('td')].map((cell) => textOf(cell).replace(/\s/g, ' '));
    expect(cells(rows[0])).toEqual(['TEST-fact.xlsx · Sheet1', '4', 'Y Fact', '1 500,5']);
    expect(cells(rows[1])[3]).toBe('K-17');
    expect(textOf(byTestId(fixture, 'sbp-rpt-explain-more'))).toContain('1');
  });

  it('gives one part no heading of its own', async () => {
    const one = { ...RATIO, view: { value: 'Plan', parts: [RATIO.view.parts[1]] } };
    const fixture = await render(one);

    expect(allByTestId(fixture, 'sbp-rpt-explain-part').length).toBe(1);
    expect(fixture.nativeElement.querySelector('h3')).toBeNull();
    expect(byTestId(fixture, 'sbp-rpt-explain-more')).toBeNull();
  });
});
