import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { SMT_DRAWER_DATA, SMT_DRAWER_REF } from '@shared/ui-kit/components/drawer';
import { byTestId, settle, textOf } from '../sbp-testing';
import { SbpFieldNameCardComponent, SbpFieldNameCardData } from './field-name-card.component';

async function render(patch: Partial<SbpFieldNameCardData> = {}) {
  const names: string[] = [];
  const name = signal('TEST borrower');
  const data: SbpFieldNameCardData = {
    letters: 'C',
    fileName: 'TEST office code',
    book: 'Office',
    name,
    byDefault: 'Office',
    given: ['TEST borrower', 'TEST issuing'],
    busy: signal(false),
    change: (value) => {
      names.push(value);
      name.set(value);
    },
    ...patch,
  };
  const drawerRef = { close: vi.fn(), afterClosed: vi.fn(), componentInstance: null };
  TestBed.configureTestingModule({
    imports: [SbpFieldNameCardComponent],
    providers: [
      { provide: SMT_DRAWER_DATA, useValue: data },
      { provide: SMT_DRAWER_REF, useValue: drawerRef },
    ],
  });
  const fixture = TestBed.createComponent(SbpFieldNameCardComponent);
  await settle(fixture);
  return { fixture, names, drawerRef };
}

describe('SbpFieldNameCardComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('holds the name of the field alone, with what the column is told and not asked', async () => {
    const { fixture } = await render();
    const host = fixture.nativeElement as HTMLElement;

    expect(textOf(byTestId(fixture, 'sbp-field-name-letters'))).toBe('Колонка C');
    const name = byTestId(fixture, 'sbp-field-name') as HTMLInputElement;
    expect(name.value).toBe('TEST borrower');
    expect(name.placeholder).toBe('Office');
    expect(textOf(name.closest('smt-control'))).toContain('Название поля в отчёте');
    expect(textOf(name.closest('smt-control'))).toContain('TEST borrower, TEST issuing');
    expect(textOf(byTestId(fixture, 'sbp-field-name-what'))).toBe('Справочник «Office»');
    // The other settings of a column are of the step of the columns of a file that is not loaded yet.
    expect(host.querySelectorAll('smt-select, smt-radio-group, [smt-checkbox]').length).toBe(0);
    expect(host.querySelectorAll('input').length).toBe(1);
  });

  it('gives the new name to the page that keeps it, and closes with "done"', async () => {
    const { fixture, names, drawerRef } = await render();
    const name = byTestId(fixture, 'sbp-field-name') as HTMLInputElement;

    name.value = ' TEST borrower ';
    name.dispatchEvent(new Event('change', { bubbles: true }));
    expect(names).toEqual([]);
    name.value = ' TEST guarantor ';
    name.dispatchEvent(new Event('change', { bubbles: true }));
    expect(names).toEqual(['TEST guarantor']);

    byTestId(fixture, 'sbp-field-name-done')?.click();
    expect(drawerRef.close).toHaveBeenCalledTimes(1);
  });
});
