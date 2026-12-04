import { TestBed } from '@angular/core/testing';
import { firstValueFrom, of, throwError } from 'rxjs';
import { describe, expect, it } from 'vitest';
import { ProblemDetail } from '@core/models/common.models';
import { ApiService } from '@core/services/api.service';
import { I18nService } from '@core/services/i18n.service';
import { SbpHttp, isNoAnswer } from './sbp-http';

const browserWords: ProblemDetail = { title: 'Error', status: 400, code: 'API_ERROR', detail: 'Failed to fetch' };
const gateway: ProblemDetail = { title: 'Error', status: 502, code: 'NETWORK_ERROR', detail: 'Http failure response' };
const refusal: ProblemDetail = {
  title: 'Validation Failed',
  status: 422,
  code: 'validation_failed',
  detail: 'refused by the server',
  messageKey: 'error.sbp.row_invalid',
};

describe('SbpHttp', () => {
  function setup(api: Record<string, () => unknown>): SbpHttp {
    TestBed.configureTestingModule({
      providers: [
        { provide: ApiService, useValue: api },
        { provide: I18nService, useValue: { translate: (key: string) => `[${key}]` } },
      ],
    });
    return TestBed.inject(SbpHttp);
  }

  const failure = (request: Promise<unknown>): Promise<ProblemDetail> =>
    request.then(
      () => Promise.reject(new Error('the request was expected to fail')),
      (problem: ProblemDetail) => problem,
    );

  it('tells a refusal of the server from a request that got no answer', () => {
    expect(isNoAnswer(browserWords)).toBe(true);
    expect(isNoAnswer(gateway)).toBe(true);
    expect(isNoAnswer(refusal)).toBe(false);
    expect(isNoAnswer({ ...browserWords, errors: [{ field: 'code', message: 'taken' }] } as ProblemDetail)).toBe(false);
  });

  it('puts a lost connection in plain words instead of the words of the browser', async () => {
    const http = setup({ post: () => throwError(() => browserWords) });
    const problem = await failure(firstValueFrom(http.post('/sbp/loads', {})));
    expect(problem.detail).toBe('[common.server_unavailable]');
    expect(problem.code).toBe('NETWORK_ERROR');
  });

  it('puts an answer that is not the server’s own in plain words too', async () => {
    const http = setup({ get: () => throwError(() => gateway) });
    expect((await failure(firstValueFrom(http.get('/sbp/refs')))).detail).toBe('[common.server_unavailable]');
  });

  it('leaves a refusal of the server as it is worded', async () => {
    const http = setup({ put: () => throwError(() => refusal), delete: () => throwError(() => refusal) });
    expect(await failure(firstValueFrom(http.put('/sbp/refs/1', {})))).toBe(refusal);
    expect(await failure(firstValueFrom(http.delete('/sbp/refs/1')))).toBe(refusal);
  });

  it('passes an answer through', async () => {
    const http = setup({ get: () => of({ id: 7 }), getBlob: () => of(new Blob(['x'])) });
    expect(await firstValueFrom(http.get('/sbp/refs/7'))).toEqual({ id: 7 });
    expect((await firstValueFrom(http.getBlob('/sbp/loads/7/rejected'))).size).toBe(1);
  });
});
