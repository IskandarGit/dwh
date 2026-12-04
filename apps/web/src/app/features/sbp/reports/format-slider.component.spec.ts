import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it } from 'vitest';
import { byTestId, settle, textOf } from '../sbp-testing';
import { SbpFormatSliderComponent } from './format-slider.component';

async function render(value = 13) {
  TestBed.configureTestingModule({ imports: [SbpFormatSliderComponent] });
  const fixture = TestBed.createComponent(SbpFormatSliderComponent);
  fixture.componentRef.setInput('label', 'Size of letters');
  fixture.componentRef.setInput('min', 11);
  fixture.componentRef.setInput('max', 20);
  fixture.componentRef.setInput('value', value);
  fixture.componentRef.setInput('testId', 'slider');
  const changed: number[] = [];
  fixture.componentInstance.changed.subscribe((next) => changed.push(next));
  await settle(fixture);
  return { fixture, changed };
}

describe('SbpFormatSliderComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('shows the number beside the thumb and names the slider for a screen reader', async () => {
    const { fixture } = await render();

    const thumb = byTestId(fixture, 'slider') as HTMLInputElement;
    expect(thumb.type).toBe('range');
    expect(thumb.min).toBe('11');
    expect(thumb.max).toBe('20');
    expect(thumb.value).toBe('13');
    expect(thumb.getAttribute('aria-label')).toBe('Size of letters');
    expect(textOf(fixture.nativeElement.querySelector('output'))).toBe('13');
  });

  it('tells the number under the thumb at every move of it', async () => {
    const { fixture, changed } = await render();
    const thumb = byTestId(fixture, 'slider') as HTMLInputElement;

    thumb.value = '17';
    thumb.dispatchEvent(new Event('input'));

    expect(changed).toEqual([17]);
  });
});
