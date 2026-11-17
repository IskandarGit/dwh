import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { of } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { SbpLoadsApiService } from '../sbp-loads.api';
import { allByTestId, byTestId, settle, textOf } from '../sbp-testing';
import { SbpKeyChosen, SbpPathChosen, SbpPeriodChosen, SbpReportSourcesComponent } from './report-sources.component';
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
      text: null,
      bookId: 13,
      constCode: '312',
      constLabel: '312 · Small business',
      auto: ['file'],
      declined: false,
      fits: [],
      fallback: null,
    },
  ],
  period: null,
  rejected: 2,
});

async function render(list: SbpSourceView[] = [aSource(), NO_COLUMN], canEdit = true) {
  const loads = { keyOptions: vi.fn(() => of([{ code: '7', name: 'First step' }])) };
  TestBed.configureTestingModule({
    imports: [SbpReportSourcesComponent],
    providers: [{ provide: SbpLoadsApiService, useValue: loads }],
  });
  const fixture = TestBed.createComponent(SbpReportSourcesComponent);
  fixture.componentRef.setInput('sources', { files: list.length, newest: '2026-11-14T10:00:00Z', list });
  fixture.componentRef.setInput('table', aTable());
  fixture.componentRef.setInput('canEdit', canEdit);
  const seen = { path: [] as SbpPathChosen[], period: [] as SbpPeriodChosen[], key: [] as SbpKeyChosen[] };
  fixture.componentInstance.path.subscribe((path) => seen.path.push(path));
  fixture.componentInstance.period.subscribe((period) => seen.period.push(period));
  fixture.componentInstance.key.subscribe((key) => seen.key.push(key));
  await settle(fixture);
  const fire = (id: string, value: unknown) =>
    fixture.debugElement.query(By.css(`[data-testid="${id}"]`)).triggerEventHandler('valueChange', value);
  return { fixture, loads, seen, fire };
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

  it('tells for every load how it reached a cut, where its period comes from and how its total stands', async () => {
    const { fixture } = await render();

    const cards = allByTestId(fixture, 'sbp-rpt-src');
    expect(cards.length).toBe(2);
    expect(textOf(byTestId(fixture, 'sbp-rpt-src-path-text'))).toBe('from column E');
    expect(textOf(byTestId(fixture, 'sbp-rpt-src-periods'))).toContain('January 2026');
    expect(textOf(byTestId(fixture, 'sbp-rpt-src-measure'))).toBe('Fact — column Y');
    expect(cards[1].classList.contains('sbp-rpt-src--warn')).toBe(true);
    expect(textOf(byTestId(fixture, 'sbp-rpt-src-key-text'))).toBe('312 · Small business');
    expect(byTestId(fixture, 'sbp-rpt-src-key-auto')).not.toBeNull();
  });

  it('gives the chosen source of the period on', async () => {
    const { seen, fire } = await render();

    fire('sbp-rpt-src-period-select', 'load');
    fire('sbp-rpt-src-period-select', 'J');

    expect(seen.period).toEqual([{ loadId: 7, source: 'load' }]);
  });

  it('offers the ways of a load to a cut when there are several', async () => {
    const two = aSource({
      dims: [
        {
          ...aSource().dims[0],
          paths: [
            { key: 'E', text: 'from column E' },
            { key: 'C>12', text: 'from column C through Office' },
          ],
        },
      ],
    });
    const { seen, fire } = await render([two]);

    fire('sbp-rpt-src-path', 'C>12');

    expect(seen.path).toEqual([{ dim: '5', loadId: 7, key: 'C>12' }]);
  });

  it('lets the row the whole file belongs to be changed: reads the rows of the book and gives the choice on', async () => {
    const { fixture, loads, seen, fire } = await render();

    byTestId(fixture, 'sbp-rpt-src-key-edit')!.click();
    await settle(fixture);
    expect(loads.keyOptions).toHaveBeenCalledWith(8, 13);
    expect(byTestId(fixture, 'sbp-rpt-src-key')?.tagName).toBe('SMT-SELECT');

    fire('sbp-rpt-src-key', '7');
    expect(seen.key).toEqual([{ loadId: 8, bookId: 13, code: '7' }]);
  });

  it('takes the key away when the choice is cleared', async () => {
    const { fixture, seen, fire } = await render();

    byTestId(fixture, 'sbp-rpt-src-key-edit')!.click();
    await settle(fixture);
    fire('sbp-rpt-src-key', null);

    expect(seen.key).toEqual([{ loadId: 8, bookId: 13, code: null }]);
  });

  it('shows a person who may not change loads no way to change them', async () => {
    const { fixture } = await render([aSource(), NO_COLUMN], false);

    expect(byTestId(fixture, 'sbp-rpt-src-key-edit')).toBeNull();
    expect(byTestId(fixture, 'sbp-rpt-src-period-select')).toBeNull();
    expect(textOf(byTestId(fixture, 'sbp-rpt-src-period'))).toContain('date of column J');
  });

  it('says that a file is out of the report when another cut of its sheet is in', async () => {
    const { fixture } = await render([aSource({ grey: true, reasons: ['the other cut goes in'], cut: 2 })]);

    expect(byTestId(fixture, 'sbp-rpt-src-grey')?.tagName).toBe('SMT-BADGE');
    expect(textOf(byTestId(fixture, 'sbp-rpt-src-file'))).toContain('TEST-fact.xlsx');
  });
});
