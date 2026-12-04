import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { of, throwError } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { SbpColumnsView, SbpCut, SbpLoadsApiService } from '../sbp-loads.api';
import { aColumnsView, byTestId, settle } from '../sbp-testing';
import { SbpUploadCutComponent } from './upload-cut.component';

const CUTS: SbpCut[] = [
  { firstRow: 10, lastRow: 21, title: ['2611', '2602'] },
  { firstRow: 23, lastRow: 41, title: ['4', '31'] },
];

async function render(view: SbpColumnsView = aColumnsView({ cuts: CUTS, cut: 1 })) {
  const api = {
    columns: vi.fn(() => of(view)),
    changeColumns: vi.fn(() => of({ ...view, cut: 2 })),
  };
  TestBed.configureTestingModule({
    imports: [SbpUploadCutComponent],
    providers: [{ provide: SbpLoadsApiService, useValue: api }],
  });
  const fixture = TestBed.createComponent(SbpUploadCutComponent);
  fixture.componentRef.setInput('loadId', 7);
  fixture.componentRef.setInput('place', 'Sheet1:A5:8');
  const chosen: (SbpCut | null)[] = [];
  fixture.componentInstance.chosen.subscribe((cut) => chosen.push(cut));
  const failed: unknown[] = [];
  fixture.componentInstance.failed.subscribe((problem) => failed.push(problem));
  await settle(fixture);
  const select = () => fixture.debugElement.query(By.css('[data-testid="sbp-upload-cut"]'));
  return { fixture, api, chosen, failed, select };
}

describe('SbpUploadCutComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('offers the cuts of the sheet in a field of the kit and says which one is loaded', async () => {
    const { fixture, api, chosen, select } = await render();

    expect(api.columns).toHaveBeenCalledWith(7);
    expect(select().name).toBe('smt-select');
    expect((select().nativeElement as HTMLElement).closest('smt-control')).not.toBeNull();
    expect(
      select()
        .componentInstance.options()
        .map((option: { label: string }) => option.label),
    ).toEqual(['срез 1 — строки 10–21 (2611, 2602…)', 'срез 2 — строки 23–41 (4, 31…)']);
    expect(select().componentInstance.value()).toBe(1);
    expect(chosen).toEqual([CUTS[0]]);
    expect(byTestId(fixture, 'sbp-upload-cut-hint')?.getAttribute('title')).toContain(
      'срезов одних и тех же итогов: 2',
    );
  });

  it('sends the cut a person chose with no change of the columns', async () => {
    const { fixture, api, chosen, select } = await render();

    select().triggerEventHandler('valueChange', 1);
    expect(api.changeColumns).not.toHaveBeenCalled();
    select().triggerEventHandler('valueChange', 2);
    await settle(fixture);

    expect(api.changeColumns).toHaveBeenCalledWith(7, [], 2);
    expect(chosen).toEqual([CUTS[0], CUTS[1]]);
    expect(select().componentInstance.value()).toBe(2);
  });

  it('shows no field for a sheet with no cuts', async () => {
    const { fixture, chosen } = await render(aColumnsView());

    expect(byTestId(fixture, 'sbp-upload-cut')).toBeNull();
    expect(chosen).toEqual([null]);
  });

  it('reads the cuts anew when the header is moved', async () => {
    const { fixture, api } = await render();

    fixture.componentRef.setInput('place', 'Sheet1:A6:9');
    await settle(fixture);

    expect(api.columns).toHaveBeenCalledTimes(2);
  });

  it('tells the step of a refusal and draws the select anew, so it shows what the load holds', async () => {
    const { fixture, api, failed, select } = await render();
    const problem = { title: 'x', status: 409, code: 'revision_conflict', detail: 'changed elsewhere' };
    api.changeColumns.mockReturnValueOnce(throwError(() => problem));
    const before: unknown = select().nativeElement;

    select().triggerEventHandler('valueChange', 2);
    await settle(fixture);

    expect(failed).toEqual([problem]);
    expect(select().nativeElement).not.toBe(before);
    expect(select().componentInstance.value()).toBe(1);
  });

  it('says when it waits for the server, so the wizard does not leave the step in the middle of a change', async () => {
    const { fixture, select } = await render();
    const working: boolean[] = [];
    fixture.componentInstance.working.subscribe((value) => working.push(value));

    select().triggerEventHandler('valueChange', 2);
    await settle(fixture);

    expect(working).toEqual([true, false]);
  });
});
