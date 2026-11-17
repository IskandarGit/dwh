import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it } from 'vitest';
import { allByTestId, byTestId, settle } from '../sbp-testing';
import { SbpFormatColorComponent } from './format-color.component';

async function render(value: string | null = null) {
  TestBed.configureTestingModule({ imports: [SbpFormatColorComponent] });
  const fixture = TestBed.createComponent(SbpFormatColorComponent);
  fixture.componentRef.setInput('label', 'Fill of cells');
  fixture.componentRef.setInput('noneLabel', 'no fill');
  fixture.componentRef.setInput('colors', ['#F3F6FA', '#DCE6F5']);
  fixture.componentRef.setInput('value', value);
  fixture.componentRef.setInput('testId', 'fill');
  const picked: string[] = [];
  fixture.componentInstance.picked.subscribe((color) => picked.push(color));
  await settle(fixture);
  return { fixture, picked };
}

describe('SbpFormatColorComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('offers "none" and the colours, each a button of that colour, and marks the one that is set', async () => {
    const { fixture } = await render('#dce6f5');

    const none = byTestId(fixture, 'fill-none')!;
    const swatches = allByTestId(fixture, 'fill-swatch');
    expect(none.getAttribute('aria-label')).toBe('no fill');
    expect(none.getAttribute('aria-pressed')).toBe('false');
    expect(swatches.map((swatch) => swatch.getAttribute('data-color'))).toEqual(['#F3F6FA', '#DCE6F5']);
    expect(swatches.map((swatch) => swatch.getAttribute('aria-pressed'))).toEqual(['false', 'true']);
    expect((byTestId(fixture, 'fill-own') as HTMLInputElement).value).toBe('#dce6f5');
    expect((fixture.nativeElement as HTMLElement).getAttribute('aria-label')).toBe('Fill of cells');
  });

  it('marks "none" while no colour is set and tells an empty colour when it is pressed', async () => {
    const { fixture, picked } = await render();

    expect(byTestId(fixture, 'fill-none')!.getAttribute('aria-pressed')).toBe('true');
    allByTestId(fixture, 'fill-swatch')[0].click();
    byTestId(fixture, 'fill-none')!.click();

    expect(picked).toEqual(['#F3F6FA', '']);
  });

  it('takes any other colour from the picker of the browser, in capital letters', async () => {
    const { fixture, picked } = await render();
    const own = byTestId(fixture, 'fill-own') as HTMLInputElement;

    own.value = '#a1b2c3';
    own.dispatchEvent(new Event('input'));

    expect(picked).toEqual(['#A1B2C3']);
  });
});
