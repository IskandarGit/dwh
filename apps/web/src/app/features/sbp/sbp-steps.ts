import { Injector, WritableSignal, afterNextRender } from '@angular/core';

/**
 * The step bar of the kit moves to the step a person clicks by itself. When that step may not be opened yet, the
 * bar is put back to the step the screen really shows: first the clicked step is given to the bar (so the bar and
 * the screen agree on what was asked), and once that is drawn the real step is written over it.
 */
export function showStep(shown: WritableSignal<string>, asked: string, actual: () => string, injector: Injector): void {
  shown.set(asked);
  if (asked === actual()) return;
  afterNextRender(() => shown.set(actual()), { injector });
}
