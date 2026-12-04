import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { afterEach, describe, expect, it } from 'vitest';
import { I18nService } from '@core/services/i18n.service';
import { SMTRadioGroupComponent } from '@shared/ui-kit/components/forms/radio-group';
import { SMTSelectComponent } from '@shared/ui-kit/components/forms/select';
import { allByTestId, byTestId, settle, textOf } from '../sbp-testing';
import { SbpReportFormatComponent } from './report-format.component';
import { SbpTarget } from './sbp-report-format';
import { KEY_PLAN, aStandard } from './sbp-reports-testing';

const GRAND: SbpTarget = { type: 'part', key: 'grand', label: { key: 'sbp.reports.format.target.grand' } };
const PLAN: SbpTarget = {
  type: 'measure',
  key: KEY_PLAN,
  label: { key: 'sbp.reports.format.target.measure', args: { name: 'Plan' } },
};
const LABELS: SbpTarget = { type: 'labelcol', key: '0', label: { key: 'sbp.reports.format.target.label_width' } };

async function render(inputs: Record<string, unknown> = {}) {
  TestBed.configureTestingModule({ imports: [SbpReportFormatComponent] });
  const fixture = TestBed.createComponent(SbpReportFormatComponent);
  const all = { format: aStandard(), canOrg: true, canRep: true, ...inputs };
  for (const [name, value] of Object.entries(all)) fixture.componentRef.setInput(name, value);
  const events: unknown[] = [];
  const panel = fixture.componentInstance;
  panel.scopeChange.subscribe((scope) => events.push(['scope', scope]));
  panel.targetChange.subscribe((at) => events.push(['target', at]));
  panel.propSet.subscribe((set) => events.push(['prop', set.prop, set.value]));
  panel.propDropped.subscribe((prop) => events.push(['drop', prop]));
  panel.partReset.subscribe(() => events.push(['reset']));
  panel.scalarSet.subscribe((set) => events.push(['scalar', set.key, set.value]));
  panel.ownCleared.subscribe(() => events.push(['own-cleared']));
  panel.saved.subscribe((name) => events.push(['saved', name]));
  panel.closed.subscribe(() => events.push(['closed']));
  await settle(fixture);
  const select = (id: string) =>
    fixture.debugElement.query(By.css(`[data-testid="${id}"]`)).componentInstance as SMTSelectComponent<string>;
  const radios = () =>
    fixture.debugElement
      .queryAll(By.directive(SMTRadioGroupComponent))
      .map((group) => group.componentInstance as SMTRadioGroupComponent<unknown>);
  const input = (id: string, value: string) => {
    const field = byTestId(fixture, id) as HTMLInputElement;
    field.value = value;
    field.dispatchEvent(new Event('input'));
  };
  return { fixture, events, select, radios, input };
}

const word = (key: string, args?: Record<string, string | number>) => TestBed.inject(I18nService).translate(key, args);

describe('SbpReportFormatComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('asks where a change goes and lets a person choose only what they may change', async () => {
    const { radios, events } = await render({ canRep: false });

    const scopes = radios()[0];
    expect(scopes.options().map((option) => [option.value, option.disabled])).toEqual([
      ['org', false],
      ['rep', true],
    ]);
    expect(scopes.options()[1].hint).toBe(word('sbp.reports.format.scope.rep_denied'));
    scopes.value.set('rep');
    await Promise.resolve();
    expect(events).toEqual([['scope', 'rep']]);
  });

  it('says that nothing is picked until a part of the report is clicked', async () => {
    const { fixture } = await render();

    expect(byTestId(fixture, 'sbp-fmt-none')).not.toBeNull();
    expect(byTestId(fixture, 'sbp-fmt-reset-part')).toBeNull();
    expect(byTestId(fixture, 'sbp-fmt-fill')).toBeNull();
  });

  it('lists the parts a click may mean and tells which one is chosen', async () => {
    const { radios, events } = await render({ targets: [PLAN, GRAND], targetAt: 0 });

    const parts = radios()[1];
    expect(parts.options().map((option) => option.label)).toEqual([
      word('sbp.reports.format.target.measure', { name: 'Plan' }),
      word('sbp.reports.format.target.grand'),
    ]);
    parts.value.set(1);
    await Promise.resolve();
    expect(events).toEqual([['target', 1]]);
  });

  it('sets the fill, the colour of the text, bold and italic of the picked part', async () => {
    const { fixture, events } = await render({ targets: [GRAND] });

    expect(
      allByTestId(fixture, 'sbp-fmt-fill-swatch')
        .filter((swatch) => swatch.getAttribute('aria-pressed') === 'true')
        .map((swatch) => swatch.getAttribute('data-color')),
    ).toEqual(['#DCE6F5']);
    expect(byTestId(fixture, 'sbp-fmt-bold')!.getAttribute('aria-pressed')).toBe('true');
    expect(byTestId(fixture, 'sbp-fmt-italic')!.getAttribute('aria-pressed')).toBe('false');

    allByTestId(fixture, 'sbp-fmt-fill-swatch')[6].click();
    byTestId(fixture, 'sbp-fmt-fill-none')!.click();
    allByTestId(fixture, 'sbp-fmt-color-swatch')[2].click();
    byTestId(fixture, 'sbp-fmt-color-none')!.click();
    byTestId(fixture, 'sbp-fmt-bold')!.click();
    byTestId(fixture, 'sbp-fmt-italic')!.click();
    byTestId(fixture, 'sbp-fmt-reset-part')!.click();

    expect(events).toEqual([
      ['prop', 'fill', '#FFF2CC'],
      ['prop', 'fill', ''],
      ['prop', 'color', '#C00000'],
      ['drop', 'color'],
      ['prop', 'bold', false],
      ['prop', 'italic', true],
      ['reset'],
    ]);
  });

  it('sets the width and the decimals of a value; a column of labels has its width alone', async () => {
    const format = { ...aStandard(), measures: { [KEY_PLAN]: { width: 140, dec: 1 } } };
    const { fixture, events, select, input } = await render({ format, targets: [PLAN], width: 140 });

    expect((byTestId(fixture, 'sbp-fmt-width') as HTMLInputElement).value).toBe('140');
    expect(select('sbp-fmt-part-dec').value()).toBe('1');
    input('sbp-fmt-width', '180');
    byTestId(fixture, 'sbp-fmt-auto-width')!.click();
    select('sbp-fmt-part-dec').value.set('2');
    select('sbp-fmt-part-dec').value.set('');
    expect(events).toEqual([
      ['prop', 'width', 180],
      ['drop', 'width'],
      ['prop', 'dec', 2],
      ['drop', 'dec'],
    ]);
    TestBed.resetTestingModule();

    const labels = await render({ targets: [LABELS], width: 200 });
    expect(byTestId(labels.fixture, 'sbp-fmt-width')).not.toBeNull();
    expect(byTestId(labels.fixture, 'sbp-fmt-fill-none')).toBeNull();
    expect(byTestId(labels.fixture, 'sbp-fmt-part-dec')).toBeNull();
    expect((byTestId(labels.fixture, 'sbp-fmt-auto-width') as HTMLButtonElement).disabled).toBe(true);
  });

  it('sets the settings of the whole table: the font, the sizes, the lines, the decimals, the labels', async () => {
    const { events, select, input } = await render();

    expect(select('sbp-fmt-font').value()).toBe('std');
    expect(
      select('sbp-fmt-dec')
        .options()
        .map((option) => option.id),
    ).toEqual(['auto', '0', '1', '2', 'asis']);
    select('sbp-fmt-font').value.set('times');
    input('sbp-fmt-size', '16');
    input('sbp-fmt-row-height', '40');
    select('sbp-fmt-grid').value.set('full');
    select('sbp-fmt-align').value.set('center');
    select('sbp-fmt-dec').value.set('asis');
    select('sbp-fmt-repeat').value.set('1');
    select('sbp-fmt-long').value.set('1');

    expect(events).toEqual([
      ['scalar', 'font', 'times'],
      ['scalar', 'size', 16],
      ['scalar', 'rowH', 40],
      ['scalar', 'grid', 'full'],
      ['scalar', 'align', 'center'],
      ['scalar', 'dec', 'asis'],
      ['scalar', 'repeat', true],
      ['scalar', 'wrapLabels', true],
    ]);
  });

  it('saves the format of the organization under a name and asks for the name when there is none', async () => {
    const { fixture, events } = await render();
    const component = fixture.componentInstance as unknown as { setName(value: string): void };

    byTestId(fixture, 'sbp-fmt-save')!.click();
    await settle(fixture);
    expect(events).toEqual([]);
    expect(textOf(byTestId(fixture, 'sbp-fmt-org'))).toContain(word('sbp.reports.format.org.name_required'));

    component.setName('  TEST look  ');
    byTestId(fixture, 'sbp-fmt-save')!.click();
    expect(events).toEqual([['saved', 'TEST look']]);
  });

  it('counts what the report changes alone and takes it away; says what went wrong', async () => {
    const { fixture, events } = await render({ own: 3, message: 'TEST saved', error: 'TEST refused' });

    expect(textOf(byTestId(fixture, 'sbp-fmt-own'))).toContain(word('sbp.reports.format.own_count', { n: 3 }));
    byTestId(fixture, 'sbp-fmt-own-clear')!.click();
    byTestId(fixture, 'sbp-fmt-close')!.click();

    expect(events).toEqual([['own-cleared'], ['closed']]);
    expect(textOf(byTestId(fixture, 'sbp-fmt-message'))).toContain('TEST saved');
    expect(textOf(byTestId(fixture, 'sbp-fmt-error'))).toContain('TEST refused');
  });

  it('gives a person without the right no way to save the format of the organization', async () => {
    const { fixture } = await render({ canOrg: false, own: 2 });

    expect(byTestId(fixture, 'sbp-fmt-save')).toBeNull();
    expect(byTestId(fixture, 'sbp-fmt-name')).toBeNull();
    expect(byTestId(fixture, 'sbp-fmt-own-clear')).not.toBeNull();
  });
});
