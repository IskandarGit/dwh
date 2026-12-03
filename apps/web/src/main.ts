import { bootstrapApplication } from '@angular/platform-browser';
import { inject, provideAppInitializer } from '@angular/core';
import { provideRouter, withComponentInputBinding, withNavigationErrorHandler } from '@angular/router';
import { provideHttpClient, withFetch, withInterceptors, withXsrfConfiguration } from '@angular/common/http';
import { idempotencyKeyInterceptor } from './app/core/http/idempotency-key.interceptor';
import { sessionExpiredInterceptor } from './app/core/http/session-expired.interceptor';
import { tellScreenNotFetched } from './app/core/http/screen-load-error';
import { AppComponent } from './app/app.component';
import { routes } from './app/app.routes';
import { I18nService } from './app/core/services/i18n.service';
import { LanguageTabSync } from './app/core/services/language-tab-sync';
import { IdleLockService } from './app/core/services/idle-lock.service';
import { SbpNavService } from './app/features/sbp/sbp-nav.service';
import { basePathInterceptor } from './app/core/http/base-path.interceptor';

bootstrapApplication(AppComponent, {
  providers: [
    provideRouter(routes, withComponentInputBinding(), withNavigationErrorHandler(tellScreenNotFetched)),
    provideHttpClient(
      withFetch(),
      withXsrfConfiguration({ cookieName: 'XSRF-TOKEN', headerName: 'X-XSRF-TOKEN' }),
      // Order matters: a 401 is seen once, after the retries of a keyed change are over; the folder of the
      // address is added last, so the others see the path the program means.
      withInterceptors([sessionExpiredInterceptor, idempotencyKeyInterceptor, basePathInterceptor]),
    ),
    provideAppInitializer(() => inject(I18nService).initialize()),
    provideAppInitializer(() => inject(LanguageTabSync).start()),
    // Created at start so it follows sign-in and sign-out by itself.
    provideAppInitializer(() => void inject(IdleLockService)),
    // The menu section of module sbp: the shell shows it when this service is provided.
    SbpNavService,
  ],
}).catch((err) => console.error(err));
