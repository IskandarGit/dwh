import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Observable, of, throwError } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { SbpFormat, SbpTarget } from './sbp-report-format';
import { SbpReportFormatStore } from './sbp-report-format.store';
import { SbpFormatsView, SbpReportsApiService } from './sbp-reports.api';
import { KEY_FACT, KEY_PLAN, aFormats, aSheetFormat, aStandard } from './sbp-reports-testing';

const GRAND: SbpTarget = { type: 'part', key: 'grand', label: { key: 'x' } };
const PLAN: SbpTarget = { type: 'measure', key: KEY_PLAN, label: { key: 'x' } };

function make(formats: SbpFormatsView = aFormats(), mayOwn = true) {
  const api = {
    formats: vi.fn((): Observable<SbpFormatsView> => of(formats)),
    saveFormat: vi.fn((name: string, format: SbpFormat): Observable<SbpFormatsView> =>
      of({ ...formats, active: 'u:9', revision: 1, saved: [...formats.saved, { id: 'u:9', name, format }] }),
    ),
    chooseFormat: vi.fn((id: string, revision: number): Observable<SbpFormatsView> =>
      of({ ...formats, active: id, revision: revision + 1 }),
    ),
  };
  TestBed.configureTestingModule({
    providers: [SbpReportFormatStore, { provide: SbpReportsApiService, useValue: api }],
  });
  const store = TestBed.inject(SbpReportFormatStore);
  store.ownerIs(signal(mayOwn));
  return { store, api };
}

describe('SbpReportFormatStore', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('reads the formats at once and puts the one in force on the screen', () => {
    const { store, api } = make(aFormats({ active: 'u:7' }));

    expect(api.formats).toHaveBeenCalledTimes(1);
    expect(store.lookId()).toBe('u:7');
    expect(store.inForce()?.size).toBe(16);
    expect(store.standard()).toEqual(aStandard());
    expect(store.changed()).toBe(false);
    expect(store.canOrg()).toBe(true);
    expect(store.canFormat()).toBe(true);
  });

  it('shows the standard format when the one in force is no longer listed', () => {
    const { store } = make(aFormats({ active: 'u:404' }));

    expect(store.lookId()).toBe('std');
    expect(store.inForce()).toEqual(aStandard());
  });

  it('changes the format of the organization on the screen alone until it is saved under a name', () => {
    const { store, api } = make();
    store.toggle();
    store.pick([PLAN, GRAND]);
    store.setTargetAt(1);

    store.setProp('fill', '#FFF2CC');
    store.setScalar('rowH', 40);

    expect(store.target()).toEqual(GRAND);
    expect(store.inForce()?.parts?.['grand'].fill).toBe('#FFF2CC');
    expect(store.changed()).toBe(true);
    expect(store.own()).toBe(0);
    expect(api.saveFormat).not.toHaveBeenCalled();

    store.save('TEST look 2');
    expect(api.saveFormat).toHaveBeenCalledWith(
      'TEST look 2',
      expect.objectContaining({ rowH: 40, parts: expect.objectContaining({ grand: { fill: '#FFF2CC', bold: true } }) }),
    );
    expect(store.lookId()).toBe('u:9');
    expect(store.changed()).toBe(false);
    expect(store.message()).toContain('TEST look 2');
  });

  it('keeps a change of one report apart and hands it over to be saved with the report', () => {
    const { store } = make();
    store.setScope('rep');
    store.pick([GRAND]);

    store.setProp('italic', true);
    store.resize({ kind: 'value', at: 1, width: 150 }, [KEY_PLAN, KEY_FACT]);
    store.resize({ kind: 'label', at: 0, width: 220 }, [KEY_PLAN, KEY_FACT]);

    expect(store.scope()).toBe('rep');
    expect(store.changed()).toBe(false);
    expect(store.own()).toBe(3);
    expect(store.ownToSave()).toEqual({
      parts: { grand: { italic: true } },
      measures: { [KEY_FACT]: { width: 150 } },
      labelW: { '0': { width: 220 } },
    });
    expect(store.inForce()?.parts?.['grand']).toEqual({ fill: '#DCE6F5', bold: true, italic: true });

    store.clearOwn();
    expect(store.ownToSave()).toBeNull();
  });

  it('takes what a report changes with the report that is opened and drops what was picked', () => {
    const { store } = make();
    store.pick([GRAND]);

    store.setReport({ size: 16 });

    expect(store.target()).toBeNull();
    expect(store.own()).toBe(1);
    expect(store.inForce()?.size).toBe(16);
    store.setReport(null);
    expect(store.own()).toBe(0);
  });

  it('puts a format from the list in force for the organization and keeps what the report changes', () => {
    const { store, api } = make();
    store.setReport({ rowH: 40 });
    store.pick([GRAND]);
    store.setProp('fill', '#FFF2CC');

    store.choose('sb');

    expect(api.chooseFormat).toHaveBeenCalledWith('sb', 0);
    expect(store.lookId()).toBe('sb');
    expect(store.changed()).toBe(false);
    expect(store.inForce()).toEqual({ ...aSheetFormat(), rowH: 40 });
    expect(store.formats()?.revision).toBe(1);
  });

  it('goes back to the standard format: it is put in force and the report changes nothing', () => {
    const { store, api } = make(aFormats({ active: 'sb', revision: 4 }));
    store.setReport({ rowH: 40 });

    store.backToStandard();

    expect(api.chooseFormat).toHaveBeenCalledWith('std', 4);
    expect(store.lookId()).toBe('std');
    expect(store.inForce()).toEqual(aStandard());
    expect(store.own()).toBe(0);
  });

  it('drops what was changed and not saved when the standard format is in force already', () => {
    const { store, api } = make();
    store.pick([GRAND]);
    store.setProp('fill', '#FFF2CC');

    store.backToStandard();

    expect(api.chooseFormat).not.toHaveBeenCalled();
    expect(store.changed()).toBe(false);
    expect(store.inForce()).toEqual(aStandard());
  });

  it('lets a person without the right change only the report: the format of the organization stays', () => {
    const { store, api } = make(aFormats({ canEdit: false }));
    store.pick([GRAND]);

    expect(store.canOrg()).toBe(false);
    expect(store.scope()).toBe('rep');
    store.setProp('fill', '#FFF2CC');
    store.resetPart();
    store.setProp('bold', false);
    store.dropProp('fill');
    store.choose('sb');
    store.save('TEST');
    store.backToStandard();

    expect(store.changed()).toBe(false);
    expect(store.ownToSave()).toEqual({ parts: { grand: { bold: false } } });
    expect(api.chooseFormat).not.toHaveBeenCalled();
    expect(api.saveFormat).not.toHaveBeenCalled();
  });

  it('changes nothing for a person who may change neither the organization nor the report', () => {
    const { store } = make(aFormats({ canEdit: false }), false);
    store.pick([GRAND]);

    store.setProp('fill', '#FFF2CC');
    store.setScalar('size', 16);

    expect(store.canFormat()).toBe(false);
    expect(store.inForce()).toEqual(aStandard());
  });

  it('closes the panel with nothing picked and says what the server refused', () => {
    const { store, api } = make();
    store.toggle();
    store.pick([GRAND]);
    store.toggle();
    expect(store.open()).toBe(false);
    expect(store.target()).toBeNull();

    api.chooseFormat.mockReturnValueOnce(throwError(() => ({ status: 409, title: 'x', detail: 'TEST stale' })));
    store.choose('sb');

    expect(store.error()).toContain('TEST stale');
    expect(store.busy()).toBe(false);
    expect(store.lookId()).toBe('std');
  });
});
