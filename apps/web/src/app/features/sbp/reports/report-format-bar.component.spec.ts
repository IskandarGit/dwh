import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { afterEach, describe, expect, it } from 'vitest';
import { I18nService } from '@core/services/i18n.service';
import { SMTSelectComponent } from '@shared/ui-kit/components/forms/select';
import { byTestId, settle, textOf } from '../sbp-testing';
import { SbpReportFormatBarComponent } from './report-format-bar.component';
import { aFormats } from './sbp-reports-testing';

async function render(inputs: Record<string, unknown> = {}) {
  TestBed.configureTestingModule({ imports: [SbpReportFormatBarComponent] });
  const fixture = TestBed.createComponent(SbpReportFormatBarComponent);
  const all = { formats: aFormats(), lookId: 'std', canOrg: true, canRep: true, ...inputs };
  for (const [name, value] of Object.entries(all)) fixture.componentRef.setInput(name, value);
  const events: string[] = [];
  fixture.componentInstance.chosen.subscribe((id) => events.push('chosen:' + id));
  fixture.componentInstance.toggled.subscribe(() => events.push('toggled'));
  fixture.componentInstance.standard.subscribe(() => events.push('standard'));
  await settle(fixture);
  const select = () =>
    fixture.debugElement.query(By.directive(SMTSelectComponent))?.componentInstance as
      SMTSelectComponent<string> | undefined;
  return { fixture, events, select };
}

const word = (key: string, args?: Record<string, string | number>) => TestBed.inject(I18nService).translate(key, args);

describe('SbpReportFormatBarComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('lists the formats of the program by their names and the saved ones after them', async () => {
    const { select } = await render();

    expect(select()!.options()).toEqual([
      { id: 'std', label: word('sbp.reports.format.preset.std') },
      { id: 'sb', label: word('sbp.reports.format.preset.sb') },
      { id: 'u:7', label: 'TEST look', subLabel: word('sbp.reports.format.saved_look') },
    ]);
    expect(select()!.value()).toBe('std');
  });

  it('tells the format chosen, the press of "format" and the way back to the standard one', async () => {
    const { fixture, events, select } = await render({ lookId: 'sb' });

    select()!.value.set('std');
    select()!.value.set('sb');
    byTestId(fixture, 'sbp-fmt-toggle')!.click();
    byTestId(fixture, 'sbp-fmt-standard')!.click();

    expect(events).toEqual(['chosen:std', 'toggled', 'standard']);
  });

  it('stands in the head of a report as quiet controls: a list with no label above, "format" by its sign', async () => {
    const { fixture, select } = await render();

    expect(fixture.nativeElement.querySelector('smt-control')).toBeNull();
    expect(select()!.ariaLabel()).toBe(word('sbp.reports.format.look'));
    const toggle = byTestId(fixture, 'sbp-fmt-toggle')!;
    expect(toggle.classList.contains('smt-button--icon-only')).toBe(true);
    expect(toggle.classList.contains('smt-button--ghost')).toBe(true);
    expect(toggle.getAttribute('aria-label')).toBe(word('sbp.reports.format.button'));
    expect(toggle.getAttribute('title')).toBe(word('sbp.reports.format.button'));
    expect(textOf(toggle)).toBe('format_paint');
  });

  it('keeps the way back to the standard format out of sight while that format is on the screen unchanged', async () => {
    const shown = async (inputs: Record<string, unknown>) => {
      const { fixture } = await render(inputs);
      const there = byTestId(fixture, 'sbp-fmt-standard') !== null;
      TestBed.resetTestingModule();
      return there;
    };

    expect(await shown({})).toBe(false);
    expect(await shown({ lookId: 'sb' })).toBe(true);
    expect(await shown({ lookId: 'u:7' })).toBe(true);
    expect(await shown({ changed: true })).toBe(true);
    expect(await shown({ own: 1 })).toBe(true);
    // The formats are not read yet: nothing says the format on the screen is the standard one.
    expect(await shown({ formats: null })).toBe(true);
  });

  it('says what is changed and not saved yet', async () => {
    const none = await render();
    expect(byTestId(none.fixture, 'sbp-fmt-note')).toBeNull();
    TestBed.resetTestingModule();

    const { fixture } = await render({ changed: true, own: 2, open: true });
    expect(textOf(byTestId(fixture, 'sbp-fmt-note'))).toBe(
      word('sbp.reports.format.changed') + ' · ' + word('sbp.reports.format.own_n', { n: 2 }),
    );
    expect(byTestId(fixture, 'sbp-fmt-toggle')!.getAttribute('aria-pressed')).toBe('true');
  });

  it('gives a person who may change only this report the button alone: no list, no way back', async () => {
    const { fixture, select } = await render({ canOrg: false, lookId: 'sb' });

    expect(select()).toBeUndefined();
    expect(byTestId(fixture, 'sbp-fmt-standard')).toBeNull();
    expect(byTestId(fixture, 'sbp-fmt-toggle')).not.toBeNull();
  });
});
