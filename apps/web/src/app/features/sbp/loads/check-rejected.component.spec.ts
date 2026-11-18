import { TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { SbpCheckView, SbpLoadsApiService } from '../sbp-loads.api';
import { aCheckView, allByTestId, byTestId, settle, textOf } from '../sbp-testing';
import { SbpCheckRejectedComponent } from './check-rejected.component';

async function render(view: SbpCheckView = aCheckView(), pre = true) {
  const api = { rejected: vi.fn(() => of(new Blob(['x']))) };
  TestBed.configureTestingModule({
    imports: [SbpCheckRejectedComponent],
    providers: [{ provide: SbpLoadsApiService, useValue: api }],
  });
  const fixture = TestBed.createComponent(SbpCheckRejectedComponent);
  fixture.componentRef.setInput('check', view);
  fixture.componentRef.setInput('pre', pre);
  await settle(fixture);
  return { fixture, api };
}

describe('SbpCheckRejectedComponent', () => {
  afterEach(() => {
    TestBed.resetTestingModule();
    vi.restoreAllMocks();
  });

  it('lists the rows that are not loaded with their number, the values of their links and the reason', async () => {
    const { fixture } = await render();

    expect(textOf(byTestId(fixture, 'sbp-check-rejected-title'))).toBe('Строки, которые не загрузятся — 2');
    expect(byTestId(fixture, 'sbp-check-rejected')?.tagName).toBe('UI-LOCAL-TABLE');
    expect(allByTestId(fixture, 'sbp-check-rejected-row').map((cell) => textOf(cell))).toEqual(['5', '9']);
    expect(textOf(byTestId(fixture, 'sbp-check-rejected'))).toContain('A: 62');
    expect(byTestId(fixture, 'sbp-check-show-all')).toBeNull();
  });

  it('says the rows are not loaded once the load is in, and asks for all of them when only the first are shown', async () => {
    const { fixture } = await render(aCheckView({ status: 'loaded', rejectedCount: 40 }), false);
    let asked = 0;
    fixture.componentInstance.showAll.subscribe(() => asked++);

    expect(textOf(byTestId(fixture, 'sbp-check-rejected-title'))).toBe('Строки, которые не загружены — 40');
    byTestId(fixture, 'sbp-check-show-all')?.click();
    expect(asked).toBe(1);
  });

  it('hands the list over as an Excel file named after the file of the load', async () => {
    const { fixture, api } = await render();
    const saved: string[] = [];
    vi.spyOn(URL, 'createObjectURL').mockReturnValue('blob:test');
    vi.spyOn(URL, 'revokeObjectURL').mockImplementation(() => undefined);
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) {
      saved.push(this.download);
    });

    byTestId(fixture, 'sbp-check-download')?.click();
    await settle(fixture);

    expect(api.rejected).toHaveBeenCalledWith(7, 'ru');
    expect(saved).toEqual(['не загружено — TEST-load.xlsx']);
  });

  it('tells the check when the list could not be handed over', async () => {
    const { fixture, api } = await render();
    const problem = { title: 'x', status: 500, code: 'internal', detail: 'failed' };
    api.rejected.mockReturnValueOnce(throwError(() => problem));
    const failed: unknown[] = [];
    fixture.componentInstance.failed.subscribe((value) => failed.push(value));

    byTestId(fixture, 'sbp-check-download')?.click();
    await settle(fixture);

    expect(failed).toEqual([problem]);
    expect((byTestId(fixture, 'sbp-check-download') as HTMLButtonElement).disabled).toBe(false);
  });
});
