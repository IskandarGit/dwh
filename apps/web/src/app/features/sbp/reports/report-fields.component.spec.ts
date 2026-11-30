import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it } from 'vitest';
import { I18nService } from '@core/services/i18n.service';
import { tickInZone } from '@shared/ui-kit/testing/zone-tick';
import { allByTestId, byTestId, settle, textOf } from '../sbp-testing';
import { SbpFieldPut, SbpReportFieldsComponent } from './report-fields.component';
import { SbpReportDrag } from './sbp-report-drag';
import { SbpFieldView } from './sbp-reports.api';
import { aField } from './sbp-reports-testing';

const FIELDS: SbpFieldView[] = [
  aField({ dim: '5', name: 'District', on: ['rows'] }),
  aField({ dim: '5:9', name: 'from', roleText: 'District' }),
  aField({ t: 'period', dim: null, name: 'Period' }),
  aField({ t: 'measure', dim: null, name: 'Plan', on: ['values'] }),
  aField({ t: 'measure', dim: null, name: 'Contract', id: true }),
];

async function render(fields = FIELDS, canRatio = false) {
  TestBed.configureTestingModule({ imports: [SbpReportFieldsComponent], providers: [SbpReportDrag] });
  const fixture = TestBed.createComponent(SbpReportFieldsComponent);
  // The menu of a field opens in an overlay of the page: the screen stands in the page, as in the application.
  document.body.appendChild(fixture.nativeElement);
  fixture.componentRef.setInput('fields', fields);
  fixture.componentRef.setInput('canRatio', canRatio);
  const puts: SbpFieldPut[] = [];
  let ratios = 0;
  fixture.componentInstance.put.subscribe((put) => puts.push(put));
  fixture.componentInstance.ratio.subscribe(() => ratios++);
  await settle(fixture);
  return { fixture, puts, ratios: () => ratios };
}

async function pump(fixture: ComponentFixture<SbpReportFieldsComponent>): Promise<void> {
  tickInZone();
  await fixture.whenStable();
  fixture.detectChanges();
}

/** Presses the one small button of a cut and gives the items of the menu it opens. */
async function openMenu(fixture: ComponentFixture<SbpReportFieldsComponent>, cut: number): Promise<HTMLElement[]> {
  allByTestId(fixture, 'sbp-rpt-add')[cut].querySelector<HTMLElement>('button')!.click();
  await pump(fixture);
  return Array.from(document.querySelectorAll<HTMLElement>('[role="menuitem"]'));
}

const signOf = (node: Element): string => textOf(node.querySelector('.material-symbols-outlined'));

const word = (key: string, args?: Record<string, string | number>) => TestBed.inject(I18nService).translate(key, args);

describe('SbpReportFieldsComponent', () => {
  afterEach(() => {
    document.querySelectorAll('.cdk-overlay-container').forEach((node) => node.remove());
    TestBed.resetTestingModule();
  });

  it('lists the fields in one plain list with the period and, apart, the measures; the book of a field is told on hover', async () => {
    const { fixture } = await render();

    const dims = byTestId(fixture, 'sbp-rpt-dims')!;
    const names = [...dims.querySelectorAll('.sbp-rpt-field__name')];
    expect(names.map((name) => textOf(name))).toEqual(['District', 'from', 'Period']);
    expect(dims.querySelector('.sbp-rpt-field--sub')).toBeNull();
    expect(byTestId(fixture, 'sbp-rpt-field-role')).toBeNull();
    expect(names[0].getAttribute('title')).toBeNull();
    expect(names[1].getAttribute('title')).toBe(word('sbp.reports.ui.field_book', { book: 'District' }));
    expect(byTestId(fixture, 'sbp-rpt-measures')!.querySelectorAll('[data-testid="sbp-rpt-field"]').length).toBe(2);
  });

  it('shows a field as a thing to drag, with one small button of the kit and no row of text buttons', async () => {
    const { fixture } = await render();

    expect(fixture.nativeElement.querySelectorAll('[data-testid^="sbp-rpt-to-"]').length).toBe(0);
    const fields = allByTestId(fixture, 'sbp-rpt-field');
    expect(fields.every((field) => field.getAttribute('draggable') === 'true')).toBe(true);
    expect(fields.every((field) => textOf(field.querySelector('.sbp-rpt-field__grip')) === 'drag_indicator')).toBe(
      true,
    );

    const menus = allByTestId(fixture, 'sbp-rpt-add');
    expect(menus.map((menu) => menu.tagName)).toEqual(Array(3).fill('SMT-DROPDOWN-BUTTON'));
    for (const menu of menus) {
      const trigger = menu.querySelector('button')!;
      expect(trigger.classList.contains('smt-dropdown-button__trigger--icon')).toBe(true);
      expect(trigger.getAttribute('aria-label')).toBeTruthy();
    }
    const values = allByTestId(fixture, 'sbp-rpt-add-value');
    expect(values.length).toBe(2);
    for (const button of values) {
      expect(button.tagName).toBe('BUTTON');
      expect(button.classList.contains('smt-button--ghost')).toBe(true);
      expect(button.getAttribute('aria-label')).toBeTruthy();
    }
    expect(byTestId(fixture, 'sbp-rpt-search')?.closest('smt-input')).not.toBeNull();
  });

  it('marks a cut that lies on a shelf by a tick on its one button, with no words beside its name', async () => {
    const { fixture } = await render();

    expect(allByTestId(fixture, 'sbp-rpt-field-where').length).toBe(0);
    expect(fixture.nativeElement.querySelector('.sbp-rpt-field__where')).toBeNull();
    const [lies, free] = allByTestId(fixture, 'sbp-rpt-add').map((menu) => menu.querySelector('button')!);
    expect(signOf(lies)).toBe('check');
    expect(signOf(free)).toBe('add');
    // Where the cut lies is said by the hint of the button, for a pointer and for a screen reader alike.
    const put = word('sbp.reports.ui.put_named', { name: 'District' });
    expect(lies.getAttribute('aria-label')).toBe(`${put} (${word('sbp.reports.ui.on.rows')})`);
    expect(lies.parentElement!.getAttribute('title')).toBe(lies.getAttribute('aria-label'));
    expect(free.getAttribute('aria-label')).toBe(word('sbp.reports.ui.put_named', { name: 'from' }));
  });

  it('shows the hint about dragging only while the report has no value', async () => {
    const full = await render();
    expect(byTestId(full.fixture, 'sbp-rpt-fields-hint')).toBeNull();
    full.fixture.nativeElement.remove();
    TestBed.resetTestingModule();

    const { fixture } = await render(FIELDS.map((field) => ({ ...field, on: field.t === 'measure' ? [] : field.on })));
    expect(textOf(byTestId(fixture, 'sbp-rpt-fields-hint'))).toBe(word('sbp.reports.ui.drag_hint'));
  });

  it('opens the shelves of a cut in a menu and ticks the shelf the cut lies on', async () => {
    const { fixture } = await render();

    const items = await openMenu(fixture, 0);

    expect(items.map((item) => signOf(item))).toEqual(['check', 'view_column', 'filter_alt', 'functions']);
  });

  it('offers no "values" for the period: it is never counted', async () => {
    const { fixture } = await render();

    const items = await openMenu(fixture, 2);

    expect(items.map((item) => signOf(item))).toEqual(['table_rows', 'view_column', 'filter_alt']);
  });

  it('asks a cut onto the shelf chosen in the menu', async () => {
    const { fixture, puts } = await render();

    (await openMenu(fixture, 2))[1].click();
    await pump(fixture);

    expect(puts.map((put) => [put.field.name, put.shelf])).toEqual([['Period', 'cols']]);
    expect(document.querySelector('[role="menu"]')).toBeNull();
  });

  it('asks again for the ticked shelf of a cut: the screen takes the cut off it', async () => {
    const { fixture, puts } = await render();

    (await openMenu(fixture, 0))[0].click();
    await pump(fixture);

    expect(puts.map((put) => [put.field.name, put.shelf])).toEqual([['District', 'rows']]);
  });

  it('puts a measure straight into the values, with no menu; one that lies there is marked and asked off', async () => {
    const { fixture, puts } = await render();
    const [plan, contract] = allByTestId(fixture, 'sbp-rpt-add-value');

    expect([plan, contract].map((button) => button.getAttribute('aria-pressed'))).toEqual(['true', 'false']);
    expect([plan, contract].map((button) => signOf(button))).toEqual(['check', 'add']);

    contract.click();
    plan.click();
    await pump(fixture);

    expect(document.querySelector('[role="menu"]')).toBeNull();
    expect(puts.map((put) => [put.field.name, put.shelf])).toEqual([
      ['Contract', 'values'],
      ['Plan', 'values'],
    ]);
  });

  it('offers a ratio only when two values can be divided', async () => {
    const off = await render(FIELDS, false);
    expect((byTestId(off.fixture, 'sbp-rpt-ratio') as HTMLButtonElement).disabled).toBe(true);
    TestBed.resetTestingModule();

    const on = await render(FIELDS, true);
    byTestId(on.fixture, 'sbp-rpt-ratio')!.click();
    expect(on.ratios()).toBe(1);
  });

  it('says so when there is nothing to make a report of', async () => {
    const { fixture } = await render([]);
    fixture.componentRef.setInput('hasLoads', false);
    await settle(fixture);

    expect(byTestId(fixture, 'sbp-rpt-dims-empty')).not.toBeNull();
    expect(allByTestId(fixture, 'sbp-rpt-field').length).toBe(0);
  });

  it('says "loading" until the list comes, instead of standing empty', async () => {
    const { fixture } = await render([]);
    fixture.componentRef.setInput('loading', true);
    await settle(fixture);

    expect(textOf(byTestId(fixture, 'sbp-rpt-fields-loading'))).toBe('Загрузка…');
    expect(byTestId(fixture, 'sbp-rpt-fields-loading')?.getAttribute('role')).toBe('status');
    expect(byTestId(fixture, 'sbp-rpt-dims')).toBeNull();
    expect(byTestId(fixture, 'sbp-rpt-fields-hint')).toBeNull();

    fixture.componentRef.setInput('loading', false);
    fixture.componentRef.setInput('fields', FIELDS);
    await settle(fixture);
    expect(byTestId(fixture, 'sbp-rpt-fields-loading')).toBeNull();
    expect(allByTestId(fixture, 'sbp-rpt-field').length).toBeGreaterThan(0);
  });

  it('offers to ask again when the list did not come', async () => {
    const { fixture } = await render([]);
    let asked = 0;
    fixture.componentInstance.retry.subscribe(() => asked++);
    fixture.componentRef.setInput('failed', true);
    await settle(fixture);

    expect(byTestId(fixture, 'sbp-rpt-fields-failed')).not.toBeNull();
    const again = byTestId(fixture, 'sbp-rpt-fields-retry');
    expect(again?.classList.contains('smt-button')).toBe(true);
    again?.click();
    expect(asked).toBe(1);
  });

  it('remembers the field a drag starts with', async () => {
    const { fixture } = await render();
    const drag = fixture.debugElement.injector.get(SbpReportDrag);

    allByTestId(fixture, 'sbp-rpt-field')[0].dispatchEvent(new Event('dragstart'));
    expect(drag.current()).toEqual({ field: FIELDS[0] });
    allByTestId(fixture, 'sbp-rpt-field')[0].dispatchEvent(new Event('dragend'));
    expect(drag.current()).toBeNull();
  });
});
