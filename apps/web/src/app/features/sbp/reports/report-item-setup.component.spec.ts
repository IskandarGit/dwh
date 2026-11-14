import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { afterEach, describe, expect, it } from 'vitest';
import { allByTestId, byTestId, settle, textOf } from '../sbp-testing';
import { SbpReportItemSetupComponent } from './report-item-setup.component';
import { SbpSelected } from './sbp-report-state';
import { SbpItemView, SbpReportSpec } from './sbp-reports.api';
import { aSpec, anItem } from './sbp-reports-testing';

async function render(spec: SbpReportSpec, selected: SbpSelected, view: SbpItemView) {
  TestBed.configureTestingModule({ imports: [SbpReportItemSetupComponent] });
  const fixture = TestBed.createComponent(SbpReportItemSetupComponent);
  fixture.componentRef.setInput('spec', spec);
  fixture.componentRef.setInput('selected', selected);
  fixture.componentRef.setInput('view', view);
  fixture.componentRef.setInput('valueNames', ['Plan', 'Fact', 'Fact / Plan, %']);
  const changes: SbpReportSpec[] = [];
  let closed = 0;
  fixture.componentInstance.changed.subscribe((next) => changes.push(next));
  fixture.componentInstance.closed.subscribe(() => closed++);
  await settle(fixture);
  const fire = (id: string, event: string, value: unknown, n = 0) =>
    fixture.debugElement.queryAll(By.css(`[data-testid="${id}"]`))[n].triggerEventHandler(event, value);
  return { fixture, changes, closed: () => closed, fire };
}

const LEVEL = anItem({
  roles: [
    { value: '5', text: 'to' },
    { value: '5:9', text: 'from' },
  ],
  noPath: ['TEST-plan.xlsx · Sheet1'],
  labels: [
    { value: 'code', text: 'code' },
    { value: 'name', text: 'name' },
    { value: '12', text: 'Region' },
  ],
});

describe('SbpReportItemSetupComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('sets a cut of the rows: its role, what it is signed with, the order, whether same signs are one row', async () => {
    const { fixture, changes, fire } = await render(aSpec(), { shelf: 'rows', i: 0 }, LEVEL);

    expect(textOf(byTestId(fixture, 'sbp-rpt-setup-title'))).toContain('District');
    expect(allByTestId(fixture, 'sbp-rpt-setup-label').length).toBe(3);
    expect(byTestId(fixture, 'sbp-rpt-setup-no-path')?.tagName).toBe('SMT-ALERT');

    fire('sbp-rpt-setup-role', 'valueChange', '5:9');
    fire('sbp-rpt-setup-label', 'smtCheckedChange', true, 0);
    fire('sbp-rpt-setup-sort', 'valueChange', 'code');
    fire('sbp-rpt-setup-merged', 'smtCheckedChange', true);

    expect(changes[0].rows[0].dim).toBe('5:9');
    expect(changes[1].levels['5'].labels).toEqual(['code', 'name']);
    expect(changes[2].levels['5'].sort).toBe('code');
    expect(changes[3].levels['5'].byLabel).toBe(true);
  });

  it('sets the step of the period on rows or columns', async () => {
    const { fixture, changes, fire } = await render(aSpec(), { shelf: 'cols', i: 0 }, anItem({ label: 'Period' }));

    const kinds = fixture.debugElement.query(By.css('[data-testid="sbp-rpt-setup-kind"]')).componentInstance.options();
    expect((kinds as { id: string }[]).map((kind) => kind.id)).toEqual(['month', 'quarter', 'year', 'ytd']);
    fire('sbp-rpt-setup-kind', 'valueChange', 'ytd');

    expect(changes[0].periodKind).toBe('ytd');
  });

  it('sets a filter: the rows of a book that stay, the months from and to', async () => {
    const spec = aSpec({
      filters: [
        { t: 'level', dim: '5', codes: ['01'] },
        { t: 'period', from: '', to: '' },
      ],
    });
    const codes = anItem({
      codes: [
        { value: '01', text: '01 · North' },
        { value: '02', text: '02 · South' },
      ],
    });
    const level = await render(spec, { shelf: 'filters', i: 0 }, codes);

    expect(byTestId(level.fixture, 'sbp-rpt-setup-codes')?.tagName).toBe('SMT-MULTI-SELECT');
    level.fire('sbp-rpt-setup-codes', 'valueChange', ['01', '02']);
    byTestId(level.fixture, 'sbp-rpt-setup-codes-all')!.click();
    expect(level.changes.map((next) => next.filters[0].codes)).toEqual([['01', '02'], []]);
    TestBed.resetTestingModule();

    const period = await render(spec, { shelf: 'filters', i: 1 }, anItem({ label: 'Period' }));
    period.fixture.debugElement.query(By.css('smt-input')).triggerEventHandler('valueChange', '2026-01');
    expect(period.changes[0].filters[1]).toEqual({ t: 'period', from: '2026-01', to: '' });
  });

  it('sets a measure: how it is counted and shown, and tells where it comes from', async () => {
    const files = ['TEST-fact.xlsx — Y'];
    const { fixture, changes, fire } = await render(
      aSpec(),
      { shelf: 'values', i: 0 },
      anItem({ label: 'Plan', files }),
    );

    const aggs = fixture.debugElement.query(By.css('[data-testid="sbp-rpt-setup-agg"]')).componentInstance.options();
    expect((aggs as { id: string }[]).map((agg) => agg.id)).toEqual(['sum', 'count', 'avg', 'max', 'min']);
    expect(textOf(byTestId(fixture, 'sbp-rpt-setup-files'))).toBe('TEST-fact.xlsx — Y');
    fire('sbp-rpt-setup-agg', 'valueChange', 'avg');
    fire('sbp-rpt-setup-div', 'valueChange', 1000000);

    expect(changes[0].values[0].agg).toBe('avg');
    expect(changes[1].values[0].div).toBe(1000000);
  });

  it('counts a number of a document by its different values or by rows only', async () => {
    const spec = aSpec({ values: [{ t: 'measure', name: 'Contract', agg: 'uniq', div: 1 }] });
    const { fixture } = await render(spec, { shelf: 'values', i: 0 }, anItem({ label: 'Contract', id: true }));

    const aggs = fixture.debugElement.query(By.css('[data-testid="sbp-rpt-setup-agg"]')).componentInstance.options();
    expect((aggs as { id: string }[]).map((agg) => agg.id)).toEqual(['uniq', 'count']);
    expect(byTestId(fixture, 'sbp-rpt-setup-div')).toBeNull();
  });

  it('sets the formula of a ratio out of the values that are not ratios', async () => {
    const { fixture, changes, fire, closed } = await render(
      aSpec(),
      { shelf: 'values', i: 2 },
      anItem({ label: 'Fact / Plan, %' }),
    );

    const parts = fixture.debugElement.query(By.css('[data-testid="sbp-rpt-setup-a"]')).componentInstance.options();
    expect((parts as { id: number; label: string }[]).map((part) => part.label)).toEqual(['Plan', 'Fact']);
    fire('sbp-rpt-setup-a', 'valueChange', 0);
    fire('sbp-rpt-setup-pct', 'smtCheckedChange', false);
    byTestId(fixture, 'sbp-rpt-setup-close')!.click();

    expect(changes[0].values[2]).toEqual({ t: 'ratio', a: 0, b: 0, pct: true });
    expect(changes[1].values[2].pct).toBe(false);
    expect(closed()).toBe(1);
  });
});
