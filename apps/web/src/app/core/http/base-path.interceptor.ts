import { HttpInterceptorFn } from '@angular/common/http';
import { underBasePath } from './base-path';

/**
 * Sends every request of the program under the folder it is served from (see {@link underBasePath}). It is the
 * last interceptor: the ones before it keep seeing the path the program means ('/api/v1/…').
 */
export const basePathInterceptor: HttpInterceptorFn = (request, next) => {
  const url = underBasePath(request.url);
  return next(url === request.url ? request : request.clone({ url }));
};
