import { TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { SbpMergePair, SbpMergePreview, SbpMergeResult, SbpRefsApiService } from '../sbp-refs.api';
import { aRef, aRefItem, settle, textOf } from '../sbp-testing';
import { SbpRefMergeComponent } from './ref-merge.component';

/** The window is drawn over the page, outside the component. */
const inWindow = (id: string) => document.body.querySelector<HTMLElement>(`[data-testid="${id}"]`);

const aPair = (): SbpMergePair => ({
  a: { id: 5, name: 'TEST район (код A)', rows: 218, lockVersion: 4 },
  b: { id: 6, name: 'TEST район (код B)', rows: 208, lockVersion: 7 },
  how: 'link',
  byNameOnly: false,
  keepA: { keepId: 5, paired: 208, carried: 0, blocked: 0, nameDiffs: 0 },
  keepB: { keepId: 6, paired: 209, carried: 9, blocked: 0, nameDiffs: 1 },
  recommendedKeepId: 5,
});

const aPreview = (patch: Partial<SbpMergePreview> = {}): SbpMergePreview => ({
  keep: { id: 5, name: 'TEST район (код A)', rows: 218, lockVersion: 4 },
  absorb: { id: 6, name: 'TEST район (код B)', rows: 208, lockVersion: 7 },
  how: 'link',
  possible: true,
  paired: 208,
  keptWithCode: 208,
  keptWithout: 10,
  carriedCount: 0,
  carried: [],
  blockedCount: 0,
  blocked: [],
  nameDiffCount: 0,
  nameDiffs: [],
  columns: [],
  roles: [{ name: 'TEST заёмщика', merged: false }],
  mainRole: 'TEST офиса',
  absorbedMainRole: 'TEST офиса',
  mainRolesDiffer: false,
  usage: { loads: 8, memos: 5, keys: 0, reports: 2, bookColumns: ['«TEST Офис» · «Район B»'] },
  ...patch,
});

const aResult = (): SbpMergeResult => ({
  ref: aRef({ id: 5, name: 'TEST район' }),
  paired: 208,
  carried: 0,
  columnsAdded: 0,
  columnsHidden: 2,
  rolesMoved: 1,
  rolesMerged: 0,
  usage: { loads: 8, memos: 5, keys: 0, reports: 2, bookColumns: [] },
});

async function render(preview: SbpMergePreview = aPreview()) {
  const api = {
    list: vi.fn(() =>
      of([aRefItem({ id: 5, name: 'TEST район (код A)' }), aRefItem({ id: 6, name: 'TEST район (код B)' })]),
    ),
    mergePairs: vi.fn(() => of([aPair()])),
    mergePreview: vi.fn(() => of(preview)),
    merge: vi.fn(() => of(aResult())),
  };
  TestBed.configureTestingModule({
    imports: [SbpRefMergeComponent],
    providers: [{ provide: SbpRefsApiService, useValue: api }],
  });
  const fixture = TestBed.createComponent(SbpRefMergeComponent);
  fixture.componentRef.setInput('open', true);
  const merged: SbpMergeResult[] = [];
  let closed = 0;
  fixture.componentInstance.merged.subscribe((result) => merged.push(result));
  fixture.componentInstance.closed.subscribe(() => closed++);
  await settle(fixture);
  return { fixture, api, merged, closed: () => closed };
}

const submit = () => inWindow('sbp-merge-actions')?.querySelector<HTMLButtonElement>('[data-testid="form-submit"]');

describe('SbpRefMergeComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('opens the window of the kit with the pairs the program offers; nothing is asked or changed yet', async () => {
    const { api } = await render();

    expect(inWindow('sbp-merge')?.closest('.smt-dialog')).not.toBeNull();
    expect(textOf(inWindow('sbp-merge-pair'))).toContain('«TEST район (код A)» + «TEST район (код B)»');
    expect(textOf(inWindow('sbp-merge-pair'))).toContain('из 208 строк второго находят пару 208, без пары 0');
    expect(inWindow('sbp-merge-take-5-6')?.classList.contains('smt-button')).toBe(true);
    expect(inWindow('sbp-merge-preview')).toBeNull();
    expect(submit()?.disabled).toBe(true);
    expect(api.mergePreview).not.toHaveBeenCalled();
    expect(api.merge).not.toHaveBeenCalled();
  });

  it('takes an offered pair with the book that loses nothing staying, and shows what the merge would do', async () => {
    const { fixture, api } = await render();

    inWindow('sbp-merge-take-5-6')?.click();
    await settle(fixture);

    expect(api.mergePreview).toHaveBeenCalledWith(5, 6);
    expect(textOf(inWindow('sbp-merge-paired'))).toContain('Строк в «TEST район (код B)»: 208. Нашли пару: 208');
    expect(textOf(inWindow('sbp-merge-kept'))).toContain('Получат код нового вида: 208, останутся без него: 10');
    expect(textOf(inWindow('sbp-merge-roles'))).toContain('«TEST заёмщика»');
    expect(textOf(inWindow('sbp-merge-usage'))).toContain('загрузок — 8');
    expect(textOf(inWindow('sbp-merge-usage'))).toContain('сохранённых отчётов — 2');
    expect((inWindow('sbp-merge-kind-name') as HTMLInputElement).value).toBe('TEST район (код B)');
    expect((inWindow('sbp-merge-name') as HTMLInputElement).value).toBe('TEST район (код A)');
    expect(submit()?.disabled).toBe(false);
    expect(api.merge).not.toHaveBeenCalled();
  });

  it('merges from the revisions the preview read, under the names typed, and hands the outcome on', async () => {
    const { fixture, api, merged } = await render();
    inWindow('sbp-merge-take-5-6')?.click();
    await settle(fixture);

    const kind = inWindow('sbp-merge-kind-name') as HTMLInputElement;
    kind.value = 'Код B';
    kind.dispatchEvent(new Event('input', { bubbles: true }));
    const name = inWindow('sbp-merge-name') as HTMLInputElement;
    name.value = 'TEST район';
    name.dispatchEvent(new Event('input', { bubbles: true }));
    submit()?.click();
    await settle(fixture);

    expect(api.merge).toHaveBeenCalledWith({
      keepId: 5,
      absorbId: 6,
      keepVersion: 4,
      absorbVersion: 7,
      kindName: 'Код B',
      name: 'TEST район',
    });
    expect(merged.map((result) => result.ref.name)).toEqual(['TEST район']);
  });

  it('swaps the two books and asks the program again', async () => {
    const { fixture, api } = await render();
    inWindow('sbp-merge-take-5-6')?.click();
    await settle(fixture);

    inWindow('sbp-merge-swap')?.click();
    await settle(fixture);

    expect(api.mergePreview).toHaveBeenLastCalledWith(6, 5);
  });

  it('lists the rows carried over and the rows that stop the merge, and lets nobody merge past them', async () => {
    const { fixture, api } = await render(
      aPreview({
        possible: false,
        carriedCount: 1,
        carried: [{ code: '170', name: '170', why: null }],
        blockedCount: 1,
        blocked: [{ code: '9', name: 'TEST девятка', why: 'code_taken' }],
        nameDiffCount: 1,
        nameDiffs: [{ absorbedCode: '4', absorbedName: '4', keptCode: '314', keptName: 'TEST район' }],
      }),
    );
    inWindow('sbp-merge-take-5-6')?.click();
    await settle(fixture);

    expect(textOf(inWindow('sbp-merge-carried'))).toContain('Без пары: 1');
    expect(textOf(inWindow('sbp-merge-carried'))).toContain('170');
    expect(textOf(inWindow('sbp-merge-name-diffs'))).toContain('4 «4» → 314 «TEST район»');
    expect(textOf(inWindow('sbp-merge-blocked'))).toContain(
      '9 — TEST девятка: такой код в остающемся справочнике уже занят',
    );
    expect(inWindow('sbp-merge-kind-name')).toBeNull();
    expect(submit()?.disabled).toBe(true);
    submit()?.click();
    expect(api.merge).not.toHaveBeenCalled();
  });

  it('keeps the window open with the words of the server when the merge is refused', async () => {
    const { fixture, api, merged } = await render();
    api.merge.mockReturnValueOnce(throwError(() => ({ status: 409, detail: 'TEST справочник изменён' })));
    inWindow('sbp-merge-take-5-6')?.click();
    await settle(fixture);

    submit()?.click();
    await settle(fixture);

    expect(merged.length).toBe(0);
    expect(textOf(inWindow('sbp-merge-errors'))).toContain('TEST справочник изменён');
    expect((inWindow('sbp-merge-kind-name') as HTMLInputElement).value).toBe('TEST район (код B)');
  });
});
