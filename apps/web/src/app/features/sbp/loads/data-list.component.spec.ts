import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { SMTModalService } from '@shared/ui-kit/components/modal';
import { SbpLoadsApiService } from '../sbp-loads.api';
import { aLoadItem, allByTestId, byTestId, permissions, settle, textOf } from '../sbp-testing';
import { SbpDataListComponent } from './data-list.component';

async function render(allowed = true, confirmed = true) {
  const items = [
    aLoadItem(),
    aLoadItem({ id: 8, status: 'draft', fileName: 'TEST начатая.xlsx', counts: null, keys: [] }),
  ];
  const api = { list: vi.fn(() => of(items)), delete: vi.fn(() => of(undefined)) };
  const modal = { confirm: vi.fn(() => of(confirmed)) };
  TestBed.configureTestingModule({
    imports: [SbpDataListComponent],
    providers: [
      provideRouter([]),
      permissions(allowed),
      { provide: SbpLoadsApiService, useValue: api },
      { provide: SMTModalService, useValue: modal },
    ],
  });
  const fixture = TestBed.createComponent(SbpDataListComponent);
  await settle(fixture);
  return { fixture, api, modal };
}

/** The test ids of everything a person can press in the rows of the two tables. */
const ROW_ACTIONS = [
  'sbp-data-new-period',
  'sbp-data-replace',
  'sbp-data-remove-loaded',
  'sbp-data-continue',
  'sbp-data-remove',
];

describe('SbpDataListComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('shows the loads and the unfinished files in tables of the kit, the counts in its tiles', async () => {
    const { fixture } = await render();
    const root = fixture.nativeElement as HTMLElement;

    expect(root.querySelectorAll('ui-local-table').length).toBe(2);
    expect(root.querySelectorAll('.tiles ui-kpi-card').length).toBe(4);
    expect(textOf(byTestId(fixture, 'sbp-data-tile-loaded')?.querySelector('.kpi__value'))).toBe('8');
    expect(allByTestId(fixture, 'sbp-data-load').length).toBe(1);
    expect(allByTestId(fixture, 'sbp-data-draft').length).toBe(1);
    expect(textOf(byTestId(fixture, 'sbp-data-keys'))).toContain('Programme');
    expect(allByTestId(fixture, 'sbp-data-badge').map((badge) => badge.tagName)).toEqual(['SMT-BADGE', 'SMT-BADGE']);
  });

  it('draws every action of a row as one button of the kit: a link that leads away and a button that acts look alike', async () => {
    const { fixture } = await render();

    const actions = ROW_ACTIONS.map((id) => byTestId(fixture, id));
    expect(actions.map((action) => action?.tagName)).toEqual(['A', 'A', 'BUTTON', 'A', 'BUTTON']);
    for (const action of actions) {
      expect(action?.classList.contains('smt-button')).toBe(true);
      expect(action?.classList.contains('smt-button--sm')).toBe(true);
      // What leads away is outlined, what removes is marked as dangerous — in both tables alike.
      const look = action?.tagName === 'A' ? 'smt-button--secondary' : 'smt-button--danger';
      expect(action?.classList.contains(look)).toBe(true);
    }
    // The card is opened one way only: by the name of the file.
    expect(byTestId(fixture, 'sbp-data-card')?.querySelector('a')?.getAttribute('href')).toBe('/sbp/data/upload/7');
    expect(byTestId(fixture, 'sbp-data-upload')?.classList.contains('smt-button--primary')).toBe(true);
  });

  it('asks with the confirmation of the kit and removes the load after "yes"', async () => {
    const { fixture, api, modal } = await render();

    byTestId(fixture, 'sbp-data-remove-loaded')?.click();
    await settle(fixture);

    expect(modal.confirm).toHaveBeenCalledWith(
      expect.objectContaining({ destructive: true, message: expect.stringContaining('TEST-load.xlsx') }),
    );
    expect(api.delete).toHaveBeenCalledWith(7);
    expect(api.list).toHaveBeenCalledTimes(2);
  });

  it('leaves the load where it is after "cancel"', async () => {
    const { fixture, api } = await render(true, false);

    byTestId(fixture, 'sbp-data-remove')?.click();
    await settle(fixture);

    expect(api.delete).not.toHaveBeenCalled();
  });

  it('lets a person who only looks open a load and nothing else', async () => {
    const { fixture } = await render(false);

    expect(byTestId(fixture, 'sbp-data-card')).not.toBeNull();
    // The links of a file to the reference books are for reading too.
    expect(byTestId(fixture, 'sbp-data-links')?.tagName).toBe('A');
    for (const id of [
      'sbp-data-upload',
      'sbp-data-new-period',
      'sbp-data-replace',
      'sbp-data-remove-loaded',
      'sbp-data-continue',
    ]) {
      expect(byTestId(fixture, id)).toBeNull();
    }
  });
});
