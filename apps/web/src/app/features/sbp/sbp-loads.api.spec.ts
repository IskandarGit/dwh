import { TestBed } from '@angular/core/testing';
import { firstValueFrom, of } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import { SbpHttp } from './sbp-http';
import { SbpLoadsApiService } from './sbp-loads.api';
import { aCard, aColumnsView, aLoad } from './sbp-testing';

describe('SbpLoadsApiService', () => {
  function setup(http: Partial<Record<'get' | 'put' | 'post' | 'delete', ReturnType<typeof vi.fn>>>) {
    TestBed.configureTestingModule({ providers: [{ provide: SbpHttp, useValue: http }] });
    return TestBed.inject(SbpLoadsApiService);
  }

  it('makes a change of a load from the revision the load was last read at', async () => {
    const http = {
      get: vi.fn(() => of(aLoad({ id: 7, revision: 3 }))),
      put: vi.fn(() => of(aLoad({ id: 7, revision: 4 }))),
    };
    const api = setup(http);

    await firstValueFrom(api.get(7));
    await firstValueFrom(api.chooseSheet(7, 'Sheet2'));
    await firstValueFrom(api.setHeader(7, 'A1', 1));

    expect(http.put).toHaveBeenNthCalledWith(
      1,
      '/sbp/loads/7/sheet',
      { sheet: 'Sheet2' },
      { notifyError: false, ifMatch: 3 },
    );
    expect(http.put).toHaveBeenNthCalledWith(
      2,
      '/sbp/loads/7/header',
      { firstCell: 'A1', lastRow: 1 },
      { notifyError: false, ifMatch: 4 },
    );
  });

  it('keeps the revision of every load apart and takes it from any answer about the load', async () => {
    const http = {
      get: vi.fn((path: string) =>
        of(path.endsWith('/card') ? aCard({ loadId: 8, revision: 5 }) : aColumnsView({ loadId: 7, revision: 9 })),
      ),
      put: vi.fn(() => of(aCard({ loadId: 8, revision: 6 }))),
    };
    const api = setup(http);

    await firstValueFrom(api.columns(7));
    await firstValueFrom(api.card(8));
    await firstValueFrom(api.setKey(8, 2, '01'));

    expect(http.put).toHaveBeenCalledWith('/sbp/loads/8/keys/2', { code: '01' }, { notifyError: false, ifMatch: 5 });
  });

  it('names no revision for a load it has not read: the server refuses such a change', async () => {
    const http = { put: vi.fn(() => of(aLoad())) };
    const api = setup(http);

    await firstValueFrom(api.chooseSheet(7, 'Sheet2'));

    expect(http.put).toHaveBeenCalledWith(
      '/sbp/loads/7/sheet',
      { sheet: 'Sheet2' },
      { notifyError: false, ifMatch: null },
    );
  });

  it('makes a change from the revision another screen read the load at', async () => {
    const http = { put: vi.fn(() => of(aCard({ revision: 6 }))) };
    const api = setup(http);

    api.readAt(7, 5);
    await firstValueFrom(api.setKey(7, 2, '01'));
    await firstValueFrom(api.setKey(7, 2, '02'));

    expect(http.put).toHaveBeenNthCalledWith(
      1,
      '/sbp/loads/7/keys/2',
      { code: '01' },
      { notifyError: false, ifMatch: 5 },
    );
    expect(http.put).toHaveBeenNthCalledWith(
      2,
      '/sbp/loads/7/keys/2',
      { code: '02' },
      { notifyError: false, ifMatch: 6 },
    );
  });

  it('names the revision when the rows are loaded, a key is taken away and the columns are reset', async () => {
    const http = {
      post: vi.fn(() => of({ revision: 5 })),
      delete: vi.fn(() => of(aCard({ revision: 6 }))),
    };
    const api = setup(http);

    api.readAt(7, 4);
    await firstValueFrom(api.loadRows(7, 'ru'));
    await firstValueFrom(api.clearKey(7, 2));
    await firstValueFrom(api.resetColumns(7));

    expect(http.post).toHaveBeenCalledWith('/sbp/loads/7/load?lang=ru', {}, { notifyError: false, ifMatch: 4 });
    expect(http.delete).toHaveBeenNthCalledWith(1, '/sbp/loads/7/keys/2', { notifyError: false, ifMatch: 5 });
    expect(http.delete).toHaveBeenNthCalledWith(2, '/sbp/loads/7/columns', { notifyError: false, ifMatch: 6 });
  });
});
