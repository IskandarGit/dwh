import { inject } from '@angular/core';
import { NavigationError } from '@angular/router';
import { I18nService } from '../services/i18n.service';
import { ToastService } from '../services/toast.service';

/** What browsers say when the code of a screen could not be fetched: Chromium, Firefox, Safari, older bundlers. */
const SCREEN_NOT_FETCHED =
  /dynamically imported module|importing a module script failed|loading chunk|error loading dynamically/i;

/** A navigation failed because the code of the screen did not come: no connection, or the server is down. */
export function isScreenNotFetched(error: unknown): boolean {
  const text = error instanceof Error ? error.message : String(error ?? '');
  return SCREEN_NOT_FETCHED.test(text);
}

/**
 * Says in plain words that a screen did not open because its code could not be fetched. Without it a click on the
 * menu does nothing at all, and a person cannot tell a lost connection from a broken button.
 */
export function tellScreenNotFetched(failure: NavigationError): void {
  if (!isScreenNotFetched(failure.error)) return;
  inject(ToastService).error(inject(I18nService).translate('common.server_unavailable'));
}
