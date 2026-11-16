import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { SbpCheckView, SbpLoadsApiService } from '../sbp-loads.api';
import { aCheckView, allByTestId, byTestId, permissions, settle, textOf } from '../sbp-testing';
import { SbpUploadCheckComponent } from './upload-check.component';

const noAnswer = { title: 'x', status: 400, code: 'NETWORK_ERROR', detail: 'no answer' };

async function render(view: SbpCheckView = aCheckView(), allowed = true, firstFails = false) {
  const check = vi.fn(() => of(view));
  if (firstFails) check.mockReturnValueOnce(throwError(() => noAnswer));
  const api = {
    check,
    setPeriod: vi.fn(() => of({ ...view, period: { ...view.period, selected: 'R' } })),
    loadRows: vi.fn(() => of({ ...view, status: 'loaded' as const })),
    changeColumns: vi.fn(() => of({})),
  };
  TestBed.configureTestingModule({
    imports: [SbpUploadCheckComponent],
    providers: [provideRouter([]), permissions(allowed), { provide: SbpLoadsApiService, useValue: api }],
  });
  const fixture = TestBed.createComponent(SbpUploadCheckComponent);
  fixture.componentRef.setInput('loadId', 7);
  const ready: boolean[] = [];
  fixture.componentInstance.ready.subscribe((value) => ready.push(value));
  await settle(fixture);
  return { fixture, api, ready };
}

const tile = (fixture: Awaited<ReturnType<typeof render>>['fixture'], id: string) =>
  textOf(byTestId(fixture, id)?.querySelector('.kpi__value'));

describe('SbpUploadCheckComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('shows the counts in the tiles of the kit and the outcome in its alert', async () => {
    const { fixture, ready } = await render();

    expect(fixture.nativeElement.querySelectorAll('.tiles ui-kpi-card').length).toBe(4);
    expect([
      tile(fixture, 'sbp-check-read'),
      tile(fixture, 'sbp-check-loaded'),
      tile(fixture, 'sbp-check-rejected-count'),
    ]).toEqual(['10', '8', '2']);
    const summary = byTestId(fixture, 'sbp-check-summary');
    expect(summary?.tagName).toBe('SMT-ALERT');
    expect(summary?.classList.contains('smt-alert--warning')).toBe(true);
    expect(ready).toEqual([true]);
  });

  it('lists the rows that are not loaded in the table of the kit', async () => {
    const { fixture } = await render();

    expect(byTestId(fixture, 'sbp-check-rejected')?.tagName).toBe('UI-LOCAL-TABLE');
    expect(allByTestId(fixture, 'sbp-check-rejected-row').length).toBe(2);
    expect(byTestId(fixture, 'sbp-check-download')?.classList.contains('smt-button')).toBe(true);
  });

  it('picks where the period comes from in a select of the kit', async () => {
    const { fixture, api } = await render();

    const period = fixture.debugElement.query(By.css('[data-testid="sbp-check-period"]'));
    expect(period.name).toBe('smt-select');
    expect((period.componentInstance.options() as { id: string }[]).map((option) => option.id)).toEqual(['load', 'R']);
    period.triggerEventHandler('valueChange', 'R');
    await settle(fixture);

    expect(api.setPeriod).toHaveBeenCalledWith(7, 'R', 'ru');
  });

  it('asks the check anew with "check again"', async () => {
    const { fixture, api } = await render();

    byTestId(fixture, 'sbp-check-recheck')?.click();
    await settle(fixture);

    expect(api.check).toHaveBeenCalledTimes(2);
  });

  it('lets a person ask for the check again when it did not come', async () => {
    const { fixture, ready } = await render(aCheckView(), true, true);

    expect(textOf(byTestId(fixture, 'sbp-check-errors'))).toContain('no answer');
    expect(byTestId(fixture, 'sbp-check-tiles')).toBeNull();
    expect(ready).toEqual([false]);

    byTestId(fixture, 'sbp-check-retry')?.click();
    await settle(fixture);

    expect(byTestId(fixture, 'sbp-check-errors')).toBeNull();
    expect(byTestId(fixture, 'sbp-check-retry')).toBeNull();
    expect(byTestId(fixture, 'sbp-check-tiles')).not.toBeNull();
    expect(ready).toEqual([false, true]);
  });

  it('keeps the rows ready to load when loading them got no answer', async () => {
    const { fixture, api, ready } = await render();
    api.loadRows.mockReturnValueOnce(throwError(() => noAnswer));

    fixture.componentInstance.loadRows();
    await settle(fixture);

    expect(textOf(byTestId(fixture, 'sbp-check-errors'))).toContain('no answer');
    expect(ready).toEqual([true, true]);
  });

  it('shows the outcome when the rows were loaded by a press whose answer was lost', async () => {
    const { fixture, api } = await render();
    const done: SbpCheckView[] = [];
    fixture.componentInstance.done.subscribe((view) => done.push(view));
    api.loadRows.mockReturnValueOnce(
      throwError(() => ({
        title: 'x',
        status: 422,
        code: 'validation_failed',
        detail: 'already',
        messageKey: 'error.sbp.load_already_loaded',
      })),
    );
    api.check.mockReturnValueOnce(of({ ...aCheckView(), status: 'loaded' as const }));

    fixture.componentInstance.loadRows();
    await settle(fixture);

    expect(byTestId(fixture, 'sbp-check-errors')).toBeNull();
    expect(byTestId(fixture, 'sbp-check-done')).not.toBeNull();
    expect(done.length).toBe(1);
  });

  it('says a clean file has nothing left out and marks the outcome as a success', async () => {
    const { fixture } = await render(aCheckView({ loaded: 10, rejectedCount: 0, rejected: [] }));

    expect(byTestId(fixture, 'sbp-check-clean')).not.toBeNull();
    expect(byTestId(fixture, 'sbp-check-rejected')).toBeNull();
    expect(byTestId(fixture, 'sbp-check-summary')?.classList.contains('smt-alert--success')).toBe(true);
  });

  it('does not let a person who only looks change the period', async () => {
    const { fixture } = await render(aCheckView({ status: 'loaded' }), false);

    const period = fixture.debugElement.query(By.css('[data-testid="sbp-check-period"]'));
    expect(period.componentInstance.isDisabled()).toBe(true);
    expect(byTestId(fixture, 'sbp-check-loaded-note')).not.toBeNull();
  });

  it('reads the check anew when the columns were changed elsewhere before the rows were loaded', async () => {
    const { fixture, api } = await render();
    const done: SbpCheckView[] = [];
    fixture.componentInstance.done.subscribe((view) => done.push(view));
    api.loadRows.mockReturnValueOnce(
      throwError(() => ({ title: 'x', status: 409, code: 'revision_conflict', detail: 'changed elsewhere' })),
    );
    const read = api.check.mock.calls.length;

    fixture.componentInstance.loadRows();
    await settle(fixture);

    expect(api.check.mock.calls.length).toBe(read + 1);
    expect(done.length).toBe(0);
    expect(textOf(byTestId(fixture, 'sbp-check-errors'))).toContain('Запись уже изменил другой пользователь');
  });

  it('draws the select of the period anew after a refused change, so it shows what the load holds', async () => {
    const { fixture, api } = await render();
    const select = (): unknown => fixture.debugElement.query(By.css('[data-testid="sbp-check-period"]')).nativeElement;
    const before = select();
    api.setPeriod.mockReturnValueOnce(
      throwError(() => ({ title: 'x', status: 422, code: 'validation_failed', detail: 'refused' })),
    );

    fixture.debugElement.query(By.css('[data-testid="sbp-check-period"]')).triggerEventHandler('valueChange', 'R');
    await settle(fixture);

    expect(textOf(byTestId(fixture, 'sbp-check-errors'))).toContain('refused');
    expect(select()).not.toBe(before);
  });
});
