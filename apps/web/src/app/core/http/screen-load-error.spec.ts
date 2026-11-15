import { TestBed } from '@angular/core/testing';
import { NavigationError } from '@angular/router';
import { describe, expect, it, vi } from 'vitest';
import { I18nService } from '../services/i18n.service';
import { ToastService } from '../services/toast.service';
import { isScreenNotFetched, tellScreenNotFetched } from './screen-load-error';

describe('screen-load-error', () => {
  it('knows the words of the browsers for a screen whose code did not come', () => {
    expect(isScreenNotFetched(new TypeError('Failed to fetch dynamically imported module: http://x/chunk-A.js'))).toBe(
      true,
    );
    expect(isScreenNotFetched(new TypeError('error loading dynamically imported module: http://x/chunk-A.js'))).toBe(
      true,
    );
    expect(isScreenNotFetched(new TypeError('Importing a module script failed.'))).toBe(true);
    expect(isScreenNotFetched(new Error('Loading chunk 12 failed.'))).toBe(true);
    expect(isScreenNotFetched(new Error('Cannot read properties of undefined'))).toBe(false);
    expect(isScreenNotFetched(null)).toBe(false);
  });

  it('tells the person in plain words, and only for that failure', () => {
    const toast = { error: vi.fn() };
    TestBed.configureTestingModule({
      providers: [
        { provide: ToastService, useValue: toast },
        { provide: I18nService, useValue: { translate: (key: string) => `[${key}]` } },
      ],
    });
    const failure = (error: unknown) => new NavigationError(1, '/sbp/data', error);

    TestBed.runInInjectionContext(() =>
      tellScreenNotFetched(failure(new Error('Cannot read properties of undefined'))),
    );
    expect(toast.error).not.toHaveBeenCalled();

    TestBed.runInInjectionContext(() =>
      tellScreenNotFetched(failure(new TypeError('Failed to fetch dynamically imported module: http://x/chunk-A.js'))),
    );
    expect(toast.error).toHaveBeenCalledWith('[common.server_unavailable]');
  });
});
