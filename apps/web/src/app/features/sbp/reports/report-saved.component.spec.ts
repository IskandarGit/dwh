import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { of } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { I18nService } from '@core/services/i18n.service';
import { ReportCatalogApi } from '@shared/entity/report/report-catalog.api';
import { SMTMenuItem } from '@shared/ui-kit/components/dropdown-button';
import { SMTModalService } from '@shared/ui-kit/components/modal';
import { byTestId, settle, textOf } from '../sbp-testing';
import { SbpReportSavedComponent } from './report-saved.component';
import { SbpReportItem, SbpSavedReport } from './sbp-reports.api';
import { aSaved } from './sbp-reports-testing';

const LIST: SbpReportItem[] = [
  {
    id: 3,
    name: 'By districts',
    mine: true,
    shared: false,
    ownerName: 'TEST author',
    modifiedAt: '2026-11-14T10:00:00Z',
  },
  { id: 4, name: 'By banks', mine: false, shared: true, ownerName: 'TEST other', modifiedAt: '2026-11-14T11:00:00Z' },
];

/** The window is drawn over the page, outside the component. */
const inWindow = (id: string) => document.body.querySelector<HTMLElement>(`[data-testid="${id}"]`);

const word = (key: string, args?: Record<string, string | number>) => TestBed.inject(I18nService).translate(key, args);

interface Setup {
  active?: SbpSavedReport | null;
  canSave?: boolean;
  canShare?: boolean;
  confirmed?: boolean;
}

async function render({ active = null, canSave = true, canShare = true, confirmed = true }: Setup = {}) {
  const catalog = {
    sharing: vi.fn(() => of({ roleIds: [], revision: 1 })),
    share: vi.fn(),
    roles: vi.fn(() => of({ items: [], hasMore: false })),
  };
  TestBed.configureTestingModule({
    imports: [SbpReportSavedComponent],
    providers: [{ provide: ReportCatalogApi, useValue: catalog }],
  });
  // The windows are the real ones of the kit; only the question "remove?" is answered for the person.
  const modal = { confirm: vi.spyOn(TestBed.inject(SMTModalService), 'confirm').mockReturnValue(of(confirmed)) };
  const fixture = TestBed.createComponent(SbpReportSavedComponent);
  fixture.componentRef.setInput('reports', LIST);
  fixture.componentRef.setInput('active', active);
  fixture.componentRef.setInput('canSave', canSave);
  fixture.componentRef.setInput('canShare', canShare);
  const seen = { opened: [] as number[], saved: [] as string[], removed: 0, created: 0 };
  const bar = fixture.componentInstance;
  bar.opened.subscribe((id) => seen.opened.push(id));
  bar.saved.subscribe((name) => seen.saved.push(name));
  bar.removed.subscribe(() => seen.removed++);
  bar.created.subscribe(() => seen.created++);
  await settle(fixture);
  return { fixture, seen, modal };
}

/** The one quiet "more" button beside "save": the items of its menu and the choice of one. */
function more(fixture: ComponentFixture<SbpReportSavedComponent>) {
  const button = fixture.debugElement.query(By.css('[data-testid="sbp-rpt-more"]'));
  return {
    button,
    items: () => button.componentInstance.items() as SMTMenuItem[],
    choose: (id: string) => button.triggerEventHandler('itemSelect', id),
  };
}

describe('SbpReportSavedComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('lists the saved reports in a select of the kit with no label above and opens the one chosen', async () => {
    const { fixture, seen } = await render();

    const pick = fixture.debugElement.query(By.css('[data-testid="sbp-rpt-saved-pick"]'));
    const options = pick.componentInstance.options() as { id: number; label: string; subLabel?: string }[];
    expect(options.map((option) => option.label)).toEqual(['By districts', 'By banks']);
    expect(pick.nativeElement.closest('smt-control')).toBeNull();
    expect(pick.componentInstance.ariaLabel()).toBe(word('sbp.reports.ui.saved'));
    pick.triggerEventHandler('valueChange', 4);

    expect(seen.opened).toEqual([4]);
  });

  it('says in the list whose every report is and whether it is shared, instead of tags beside it', async () => {
    const { fixture } = await render({ active: aSaved({ shared: true }) });

    const pick = fixture.debugElement.query(By.css('[data-testid="sbp-rpt-saved-pick"]'));
    const options = pick.componentInstance.options() as { subLabel?: string }[];
    expect(options.map((option) => option.subLabel)).toEqual([
      word('sbp.reports.ui.tag.mine'),
      word('sbp.reports.ui.by', { name: 'TEST other' }) + ' · ' + word('sbp.reports.ui.tag.shared'),
    ]);
    expect(byTestId(fixture, 'sbp-rpt-tags')).toBeNull();
    expect(fixture.nativeElement.querySelector('smt-tag')).toBeNull();
  });

  it('keeps one main button "save" and one quiet "more" button with the rest, at the right edge', async () => {
    const { fixture } = await render({ active: aSaved() });

    const bar = byTestId(fixture, 'sbp-rpt-saved')!;
    const seenParts = [...bar.children].filter((node) => !node.hasAttribute('hidden'));
    expect(seenParts.map((node) => node.getAttribute('data-testid') ?? node.className)).toEqual([
      'sbp-rpt-saved-pick',
      'sbp-spacer',
      'sbp-rpt-save',
      'sbp-rpt-more',
    ]);
    expect(byTestId(fixture, 'sbp-rpt-save')!.classList.contains('smt-button--primary')).toBe(true);
    const menu = more(fixture);
    expect(menu.button.nativeElement.tagName).toBe('SMT-DROPDOWN-BUTTON');
    const trigger = menu.button.nativeElement.querySelector('button') as HTMLElement;
    expect(trigger.classList.contains('smt-dropdown-button__trigger--icon')).toBe(true);
    expect(trigger.getAttribute('aria-label')).toBe(word('sbp.reports.ui.more'));
    expect(menu.items().map((item) => item.id)).toEqual(['new', 'save_as', 'share', 'delete']);
    expect(menu.items().some((item) => item.disabled)).toBe(false);
    expect(menu.items()[3].danger).toBe(true);
  });

  it('lets the owner of the open report save it at once, share it and remove it from the menu', async () => {
    const { fixture, seen, modal } = await render({ active: aSaved({ shared: true }) });

    byTestId(fixture, 'sbp-rpt-save')!.click();
    expect(seen.saved).toEqual(['By districts']);
    expect(inWindow('sbp-rpt-save-form')).toBeNull();

    // The sharing window is the one of the platform's own reports; its own button is out of sight.
    const sharing = fixture.debugElement.query(By.css('smt-report-sharing'));
    expect(sharing.componentInstance.path()).toBe('/sbp/reports/3');
    expect(sharing.nativeElement.hasAttribute('hidden')).toBe(true);
    more(fixture).choose('share');
    expect(sharing.componentInstance.open()).toBe(true);

    more(fixture).choose('delete');
    expect(modal.confirm).toHaveBeenCalledWith(expect.objectContaining({ destructive: true }));
    expect(seen.removed).toBe(1);
  });

  it('lets a report of another person be opened only: "save" asks for a new name, no sharing, no removal', async () => {
    const { fixture, seen, modal } = await render({
      active: aSaved({ id: 4, name: 'By banks', mine: false, shared: true }),
    });

    const menu = more(fixture);
    const off = menu.items().filter((item) => item.disabled);
    expect(off.map((item) => item.id)).toEqual(['share', 'delete']);
    expect(fixture.nativeElement.querySelector('smt-report-sharing')).toBeNull();
    menu.choose('delete');
    expect(modal.confirm).not.toHaveBeenCalled();

    byTestId(fixture, 'sbp-rpt-save')!.click();
    await settle(fixture);
    expect(seen.saved).toEqual([]);
    expect(inWindow('sbp-rpt-save-form')).not.toBeNull();
  });

  it('asks for a name in a window of the kit, refuses an empty one and warns of a name already taken', async () => {
    const { fixture, seen } = await render({ active: aSaved() });

    more(fixture).choose('save_as');
    await settle(fixture);
    expect(inWindow('sbp-rpt-save-form')?.closest('.smt-dialog')).not.toBeNull();
    expect(inWindow('sbp-rpt-save-actions')?.tagName).toBe('UI-FORM-ACTIONS');
    expect(inWindow('sbp-rpt-overwrites')).not.toBeNull();

    const name = fixture.debugElement.query(By.css('[smtTestId="sbp-rpt-name"]'));
    name.triggerEventHandler('valueChange', '  ');
    inWindow('sbp-rpt-save-form')!.dispatchEvent(new Event('submit', { cancelable: true }));
    await settle(fixture);
    expect(seen.saved).toEqual([]);
    expect(textOf(inWindow('sbp-rpt-save-form'))).not.toBe('');

    name.triggerEventHandler('valueChange', ' New name ');
    await settle(fixture);
    expect(inWindow('sbp-rpt-overwrites')).toBeNull();
    inWindow('sbp-rpt-save-form')!.dispatchEvent(new Event('submit', { cancelable: true }));

    expect(seen.saved).toEqual(['New name']);
  });

  it('starts a new report from the menu; a report not saved yet is asked its name by "save"', async () => {
    const { fixture, seen } = await render();

    more(fixture).choose('new');
    expect(seen.created).toBe(1);

    byTestId(fixture, 'sbp-rpt-save')!.click();
    await settle(fixture);
    expect(seen.saved).toEqual([]);
    expect(inWindow('sbp-rpt-save-form')).not.toBeNull();
  });

  it('offers a person who may not save reports nothing that saves', async () => {
    const { fixture } = await render({ active: aSaved(), canSave: false, canShare: false });

    expect(byTestId(fixture, 'sbp-rpt-save')).toBeNull();
    expect(
      more(fixture)
        .items()
        .map((item) => item.id),
    ).toEqual(['new']);
    expect(fixture.nativeElement.querySelector('smt-report-sharing')).toBeNull();
  });
});
