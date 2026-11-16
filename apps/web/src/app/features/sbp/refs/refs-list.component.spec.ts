import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import { SbpRefsApiService } from '../sbp-refs.api';
import { aRef, aRefItem, allByTestId, byTestId, permissions, settle, textOf } from '../sbp-testing';
import { SbpRefsListComponent } from './refs-list.component';

async function render(allowed = true) {
  const live = [aRefItem(), aRefItem({ id: 2, name: 'Район', descr: 'TEST Район', rowCount: 208 })];
  const archived = [aRefItem({ id: 9, name: 'Старый', archived: true })];
  const api = {
    list: vi.fn((inArchive = false) => of(inArchive ? archived : live)),
    restore: vi.fn(() => of(aRef({ id: 9, name: 'Старый' }))),
    mergePairs: vi.fn(() => of([])),
  };
  TestBed.configureTestingModule({
    imports: [SbpRefsListComponent],
    providers: [provideRouter([]), permissions(allowed), { provide: SbpRefsApiService, useValue: api }],
  });
  const fixture = TestBed.createComponent(SbpRefsListComponent);
  await settle(fixture);
  return { fixture, api };
}

describe('SbpRefsListComponent', () => {
  it('lists the books in the table of the kit, each name leading to its page', async () => {
    const { fixture } = await render();

    expect(fixture.debugElement.queryAll(By.css('ui-local-table')).length).toBe(2);
    const names = allByTestId(fixture, 'sbp-refs-row');
    expect(names.map((name) => textOf(name))).toEqual(['Bank', 'Район']);
    expect(names[0].querySelector('a')?.getAttribute('href')).toBe('/sbp/refs/1');
    expect(textOf(byTestId(fixture, 'sbp-refs-count'))).toBe('2');
  });

  it('draws "new book" and "restore" as buttons of the kit, whatever the tag', async () => {
    const { fixture, api } = await render();

    const create = byTestId(fixture, 'sbp-refs-new');
    const restore = byTestId(fixture, 'sbp-refs-restore');
    expect(create?.tagName).toBe('A');
    expect(restore?.tagName).toBe('BUTTON');
    expect(create?.classList.contains('smt-button')).toBe(true);
    expect(restore?.classList.contains('smt-button')).toBe(true);

    restore?.click();
    await settle(fixture);
    expect(api.restore).toHaveBeenCalledWith(9);
    expect(textOf(byTestId(fixture, 'sbp-refs-notice'))).toContain('Старый');
  });

  it('opens the window that merges two books with a button of the kit and tells the outcome of a merge', async () => {
    const { fixture, api } = await render();

    const open = byTestId(fixture, 'sbp-refs-merge');
    expect(open?.tagName).toBe('BUTTON');
    expect(open?.classList.contains('smt-button')).toBe(true);
    const merge = fixture.debugElement.query(By.css('app-sbp-ref-merge'));
    expect(merge.componentInstance.open()).toBe(false);
    open?.click();
    await settle(fixture);
    expect(merge.componentInstance.open()).toBe(true);

    const lists = api.list.mock.calls.length;
    merge.triggerEventHandler('merged', {
      ref: aRef({ id: 2, name: 'Район' }),
      paired: 208,
      carried: 0,
      columnsAdded: 0,
      columnsHidden: 2,
      rolesMoved: 1,
      rolesMerged: 0,
      usage: { loads: 8, memos: 5, keys: 0, reports: 2, bookColumns: [] },
    });
    await settle(fixture);

    expect(merge.componentInstance.open()).toBe(false);
    expect(textOf(byTestId(fixture, 'sbp-refs-notice'))).toContain('объединены в «Район»: пар строк — 208');
    expect(textOf(byTestId(fixture, 'sbp-refs-notice'))).toContain('загрузок переведено — 8, отчётов — 2');
    expect(api.list.mock.calls.length).toBe(lists + 2);
  });

  it('gives a person who only looks neither "new book" nor "restore"', async () => {
    const { fixture } = await render(false);

    expect(byTestId(fixture, 'sbp-refs-new')).toBeNull();
    expect(byTestId(fixture, 'sbp-refs-merge')).toBeNull();
    expect(fixture.debugElement.query(By.css('app-sbp-ref-merge'))).toBeNull();
    expect(byTestId(fixture, 'sbp-refs-restore')).toBeNull();
    expect(allByTestId(fixture, 'sbp-refs-archive-row').length).toBe(1);
  });
});
