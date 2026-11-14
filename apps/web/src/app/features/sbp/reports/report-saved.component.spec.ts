import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { of } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ReportCatalogApi } from '@shared/entity/report/report-catalog.api';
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

interface Setup {
  active?: SbpSavedReport | null;
  canSave?: boolean;
  canShare?: boolean;
  confirmed?: boolean;
}

async function render({ active = null, canSave = true, canShare = true, confirmed = true }: Setup = {}) {
  const catalog = { sharing: vi.fn(), share: vi.fn(), roles: vi.fn(() => of({ items: [], hasMore: false })) };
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
  fixture.componentRef.setInput('canExport', true);
  const seen = { opened: [] as number[], saved: [] as string[], removed: 0, created: 0, exported: 0 };
  const bar = fixture.componentInstance;
  bar.opened.subscribe((id) => seen.opened.push(id));
  bar.saved.subscribe((name) => seen.saved.push(name));
  bar.removed.subscribe(() => seen.removed++);
  bar.created.subscribe(() => seen.created++);
  bar.exported.subscribe(() => seen.exported++);
  await settle(fixture);
  return { fixture, seen, modal };
}

describe('SbpReportSavedComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('lists the saved reports in a select of the kit and opens the one chosen', async () => {
    const { fixture, seen } = await render();

    const pick = fixture.debugElement.query(By.css('[data-testid="sbp-rpt-saved-pick"]'));
    const options = pick.componentInstance.options() as { id: number; label: string; subLabel?: string }[];
    expect(options.map((option) => option.label)).toEqual(['By districts', 'By banks']);
    expect(options[1].subLabel).toBeTruthy();
    pick.triggerEventHandler('valueChange', 4);

    expect(seen.opened).toEqual([4]);
    expect(byTestId(fixture, 'sbp-rpt-tags')).toBeNull();
  });

  it('marks whose the open report is and whether it is shared, and lets its owner save, share and remove it', async () => {
    const { fixture, seen, modal } = await render({ active: aSaved({ shared: true }) });

    expect(byTestId(fixture, 'sbp-rpt-tag-mine')?.tagName).toBe('SMT-TAG');
    expect(byTestId(fixture, 'sbp-rpt-tag-shared')).not.toBeNull();
    // The sharing window is the one of the platform's own reports.
    const sharing = fixture.debugElement.query(By.css('smt-report-sharing'));
    expect(sharing.componentInstance.path()).toBe('/sbp/reports/3');

    byTestId(fixture, 'sbp-rpt-save')!.click();
    byTestId(fixture, 'sbp-rpt-delete')!.click();

    expect(seen.saved).toEqual(['By districts']);
    expect(modal.confirm).toHaveBeenCalledWith(expect.objectContaining({ destructive: true }));
    expect(seen.removed).toBe(1);
  });

  it('lets a report of another person be opened only: no save over it, no sharing, no removal', async () => {
    const { fixture } = await render({ active: aSaved({ id: 4, name: 'By banks', mine: false, shared: true }) });

    expect(byTestId(fixture, 'sbp-rpt-tag-other')).not.toBeNull();
    expect(byTestId(fixture, 'sbp-rpt-save')).toBeNull();
    expect(byTestId(fixture, 'sbp-rpt-delete')).toBeNull();
    expect(fixture.nativeElement.querySelector('smt-report-sharing')).toBeNull();
    expect(byTestId(fixture, 'sbp-rpt-save-as')).not.toBeNull();
  });

  it('asks for a name in a window of the kit, refuses an empty one and warns of a name already taken', async () => {
    const { fixture, seen } = await render({ active: aSaved() });

    byTestId(fixture, 'sbp-rpt-save-as')!.click();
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

  it('starts a new report and downloads the table by buttons of the kit', async () => {
    const { fixture, seen } = await render();

    byTestId(fixture, 'sbp-rpt-new')!.click();
    byTestId(fixture, 'sbp-rpt-excel')!.click();

    expect(seen.created).toBe(1);
    expect(seen.exported).toBe(1);
    expect(byTestId(fixture, 'sbp-rpt-excel')!.classList.contains('smt-button--secondary')).toBe(true);
  });

  it('offers a person who may not save reports nothing that saves', async () => {
    const { fixture } = await render({ active: aSaved(), canSave: false, canShare: false });

    expect(byTestId(fixture, 'sbp-rpt-save')).toBeNull();
    expect(byTestId(fixture, 'sbp-rpt-save-as')).toBeNull();
    expect(fixture.nativeElement.querySelector('smt-report-sharing')).toBeNull();
    expect(byTestId(fixture, 'sbp-rpt-excel')).not.toBeNull();
  });
});
