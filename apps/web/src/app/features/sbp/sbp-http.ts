import { Injectable, inject } from '@angular/core';
import { Observable, catchError, throwError } from 'rxjs';
import { ProblemDetail } from '@core/models/common.models';
import { ApiService } from '@core/services/api.service';
import { I18nService } from '@core/services/i18n.service';

type Params = Parameters<ApiService['get']>[1];
type Options = Parameters<ApiService['get']>[2];

/**
 * A refusal that did not come from the server: the request never got there or the answer was not the server's own
 * (no connection, the server is down, a gateway answered for it). Such a refusal carries the words of the browser.
 */
export function isNoAnswer(problem: ProblemDetail): boolean {
  if (problem.code === 'NETWORK_ERROR') return true;
  return problem.code === 'API_ERROR' && !problem.messageKey && !problem.errors?.length;
}

/**
 * The requests of module sbp. They go the common way; a refusal that is not the server's own is put in plain words,
 * since the screens of the module show the refusal next to what caused it, as it is worded.
 */
@Injectable({ providedIn: 'root' })
export class SbpHttp {
  private readonly api = inject(ApiService);
  private readonly i18n = inject(I18nService);

  get<T>(path: string, params?: Params, options?: Options): Observable<T> {
    return this.plain(this.api.get<T>(path, params, options));
  }

  getBlob(path: string, params?: Params, options?: Options): Observable<Blob> {
    return this.plain(this.api.getBlob(path, params, options));
  }

  post<T>(path: string, body?: unknown, options?: Options): Observable<T> {
    return this.plain(this.api.post<T>(path, body, options));
  }

  put<T>(path: string, body?: unknown, options?: Options): Observable<T> {
    return this.plain(this.api.put<T>(path, body, options));
  }

  delete<T>(path: string, options?: Options): Observable<T> {
    return this.plain(this.api.delete<T>(path, options));
  }

  private plain<T>(request: Observable<T>): Observable<T> {
    return request.pipe(
      catchError((problem: ProblemDetail) =>
        throwError(() =>
          isNoAnswer(problem)
            ? { ...problem, code: 'NETWORK_ERROR', detail: this.i18n.translate('common.server_unavailable') }
            : problem,
        ),
      ),
    );
  }
}
