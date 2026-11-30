import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it } from 'vitest';
import { allByTestId, byTestId, settle, textOf } from '../sbp-testing';
import { SbpReportSourcesComponent } from './report-sources.component';
import { SbpSourceView } from './sbp-reports.api';
import { aSource, aTable } from './sbp-reports-testing';

const NO_COLUMN = aSource({
  loadId: 8,
  file: 'TEST-plan.xlsx',
  dims: [
    {
      dim: '13',
      name: 'Programme',
      role: false,
      state: 'const',
      paths: [],
      chosen: 'const',
      text: 'the whole file: 312 · Small business',
      bookId: 13,
      constCode: '312',
      constLabel: '312 · Small business',
      auto: null,
      declined: false,
      fits: [],
      fallback: null,
    },
  ],
  period: null,
  rejected: 2,
});

async function render(list: SbpSourceView[] = [aSource(), NO_COLUMN]) {
  TestBed.configureTestingModule({ imports: [SbpReportSourcesComponent] });
  const fixture = TestBed.createComponent(SbpReportSourcesComponent);
  fixture.componentRef.setInput('sources', { files: list.length, newest: '2026-11-14T10:00:00Z', list });
  fixture.componentRef.setInput('table', aTable());
  await settle(fixture);
  return { fixture };
}

describe('SbpReportSourcesComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('is folded until asked for, and tells in its title how many rows of the files are in the report', async () => {
    const { fixture } = await render();

    const list = fixture.nativeElement.querySelector('#sbp-rpt-sources-list') as HTMLElement;
    expect(list.hidden).toBe(true);
    expect(textOf(byTestId(fixture, 'sbp-rpt-sources-rows'))).toContain('12');

    const toggle = byTestId(fixture, 'sbp-rpt-sources-toggle')!;
    expect(toggle.classList.contains('smt-button')).toBe(true);
    toggle.click();
    await settle(fixture);
    expect(list.hidden).toBe(false);
    expect(toggle.getAttribute('aria-expanded')).toBe('true');
  });

  it('marks in its title that not everything fell into the rows, and lists it inside the card', async () => {
    const { fixture } = await render();
    expect(byTestId(fixture, 'sbp-rpt-sources-warn')).toBeNull();
    expect(byTestId(fixture, 'sbp-rpt-warnings')).toBeNull();

    fixture.componentRef.setInput('table', aTable({ warnings: ['TEST-plan.xlsx: no column'] }));
    await settle(fixture);

    const mark = byTestId(fixture, 'sbp-rpt-sources-warn');
    expect(mark?.tagName).toBe('SMT-BADGE');
    const warnings = byTestId(fixture, 'sbp-rpt-warnings');
    expect(warnings?.tagName).toBe('SMT-ALERT');
    expect(textOf(warnings)).toContain('TEST-plan.xlsx: no column');
    const list = fixture.nativeElement.querySelector('#sbp-rpt-sources-list') as HTMLElement;
    expect(list.contains(warnings)).toBe(true);
    expect(list.hidden).toBe(true);
  });

  it('tells for every load how it reached a field, where its period comes from and how its total stands', async () => {
    const { fixture } = await render();

    const cards = allByTestId(fixture, 'sbp-rpt-src');
    expect(cards.length).toBe(2);
    const ways = allByTestId(fixture, 'sbp-rpt-src-path-text').map((way) => textOf(way));
    expect(ways).toEqual(['from column E', 'the whole file: 312 · Small business']);
    expect(textOf(byTestId(fixture, 'sbp-rpt-src-periods'))).toContain('January 2026');
    expect(textOf(byTestId(fixture, 'sbp-rpt-src-measure'))).toBe('Fact — column Y');
    expect(cards[1].classList.contains('sbp-rpt-src--warn')).toBe(true);
  });

  it('is for reading only: nothing of a load is chosen or changed here', async () => {
    const { fixture } = await render();
    const card = byTestId(fixture, 'sbp-rpt-sources')!;

    expect(card.querySelector('smt-select')).toBeNull();
    expect(byTestId(fixture, 'sbp-rpt-src-key-edit')).toBeNull();
    expect(textOf(byTestId(fixture, 'sbp-rpt-src-period-text'))).toContain('date of column J');
  });

  it('says that the rows of a file not tied to a field stand in "not set"', async () => {
    const untied = aSource({
      dims: [{ ...aSource().dims[0], state: 'none', chosen: null, text: null }],
    });
    const { fixture } = await render([untied]);

    expect(byTestId(fixture, 'sbp-rpt-src-path-text')).toBeNull();
    expect(byTestId(fixture, 'sbp-rpt-src-key-none')).not.toBeNull();
  });

  it('says that a file is out of the report when another cut of its sheet is in', async () => {
    const { fixture } = await render([aSource({ grey: true, reasons: ['the other cut goes in'], cut: 2 })]);

    expect(byTestId(fixture, 'sbp-rpt-src-grey')?.tagName).toBe('SMT-BADGE');
    expect(textOf(byTestId(fixture, 'sbp-rpt-src-file'))).toContain('TEST-fact.xlsx');
  });
});
