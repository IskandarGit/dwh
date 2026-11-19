import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it } from 'vitest';
import { SbpCheckView } from '../sbp-loads.api';
import { aCheckView, allByTestId, byTestId, settle, textOf } from '../sbp-testing';
import { SbpCheckRejectedComponent } from './check-rejected.component';

async function render(view: SbpCheckView = aCheckView()) {
  TestBed.configureTestingModule({ imports: [SbpCheckRejectedComponent] });
  const fixture = TestBed.createComponent(SbpCheckRejectedComponent);
  fixture.componentRef.setInput('check', view);
  await settle(fixture);
  return { fixture };
}

describe('SbpCheckRejectedComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('lists the rows that are not loaded with their number, the values of their links and the reason', async () => {
    const { fixture } = await render();

    expect(byTestId(fixture, 'sbp-check-rejected')?.tagName).toBe('UI-LOCAL-TABLE');
    expect(allByTestId(fixture, 'sbp-check-rejected-row').map((cell) => textOf(cell))).toEqual(['5', '9']);
    expect(textOf(byTestId(fixture, 'sbp-check-rejected'))).toContain('A: 62');
    expect(textOf(byTestId(fixture, 'sbp-check-rejected'))).toContain('code 62 is not in the book');
    expect(byTestId(fixture, 'sbp-check-show-all')).toBeNull();
    // The title with the count and the Excel file stand beside the tabs of the check, not here.
    expect((fixture.nativeElement as HTMLElement).querySelector('h3')).toBeNull();
    expect(byTestId(fixture, 'sbp-check-download')).toBeNull();
  });

  it('asks for all the rows when only the first are shown', async () => {
    const { fixture } = await render(aCheckView({ status: 'loaded', rejectedCount: 40 }));
    let asked = 0;
    fixture.componentInstance.showAll.subscribe(() => asked++);

    expect(textOf(fixture.nativeElement as HTMLElement)).toContain('показаны первые 2');
    expect(textOf(byTestId(fixture, 'sbp-check-show-all'))).toContain('Показать все 40');
    byTestId(fixture, 'sbp-check-show-all')?.click();
    expect(asked).toBe(1);

    fixture.componentRef.setInput('disabled', true);
    await settle(fixture);
    expect((byTestId(fixture, 'sbp-check-show-all') as HTMLButtonElement).disabled).toBe(true);
  });
});
