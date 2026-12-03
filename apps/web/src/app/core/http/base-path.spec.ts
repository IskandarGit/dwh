import { readdirSync, readFileSync } from 'node:fs';
import path from 'node:path';
import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it } from 'vitest';
import { basePath, scopedName, underBasePath, withoutBasePath } from './base-path';
import { basePathInterceptor } from './base-path.interceptor';
import { idempotencyKeyInterceptor } from './idempotency-key.interceptor';
import { isSessionBound } from './session-bound';

/** Serves the test page from a folder, as an installation under https://host/acme/ does. */
function serveFrom(href: string): HTMLBaseElement {
  const base = document.createElement('base');
  base.setAttribute('href', href);
  document.head.appendChild(base);
  return base;
}

describe('basePath', () => {
  afterEach(() => document.querySelectorAll('base').forEach((base) => base.remove()));

  it('is empty at the root of an address and for a page that has no address', () => {
    expect(basePath('https://cms.example.test/')).toBe('');
    expect(basePath('http://localhost:4200/')).toBe('');
    expect(basePath('about:blank')).toBe('');
    expect(basePath('not an address')).toBe('');
    expect(basePath(null)).toBe('');
  });

  it('is the folder of the base address, however deep, without the closing slash', () => {
    expect(basePath('https://cms.example.test/acme/')).toBe('/acme');
    expect(basePath('https://cms.example.test/acme/index.html')).toBe('/acme');
    expect(basePath('https://cms.example.test/clients/acme/')).toBe('/clients/acme');
  });

  it('reads the base of the page', () => {
    expect(basePath()).toBe('');
    serveFrom('/acme/');
    expect(basePath()).toBe('/acme');
  });

  it('puts only paths of this site under the folder', () => {
    expect(underBasePath('/api/v1/sbp/refs', '/acme')).toBe('/acme/api/v1/sbp/refs');
    expect(underBasePath('/embed/board', '/acme')).toBe('/acme/embed/board');
    expect(underBasePath('https://other.example.test/api/v1/x', '/acme')).toBe('https://other.example.test/api/v1/x');
    expect(underBasePath('//other.example.test/x', '/acme')).toBe('//other.example.test/x');
    expect(underBasePath('assets/logo.svg', '/acme')).toBe('assets/logo.svg');
    expect(underBasePath('/api/v1/sbp/refs', '')).toBe('/api/v1/sbp/refs');
  });

  it('takes the folder off a path the browser reports, and only a whole folder name', () => {
    expect(withoutBasePath('/acme/api/v1/sbp/refs', '/acme')).toBe('/api/v1/sbp/refs');
    expect(withoutBasePath('/acme', '/acme')).toBe('/');
    expect(withoutBasePath('/acmeworks/api/v1/x', '/acme')).toBe('/acmeworks/api/v1/x');
    expect(withoutBasePath('/api/v1/sbp/refs', '')).toBe('/api/v1/sbp/refs');
  });

  it('names storage keys and tab channels apart for an installation in a folder, and as before at the root', () => {
    expect(scopedName('smc-session', '')).toBe('smc-session');
    expect(scopedName('smc-session', '/acme')).toBe('smc-session:/acme');
    expect(scopedName('smc-session', '/acme')).not.toBe(scopedName('smc-session', '/other'));
  });
});

describe('basePathInterceptor', () => {
  let client: HttpClient;
  let http: HttpTestingController;

  function start(): void {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([idempotencyKeyInterceptor, basePathInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    client = TestBed.inject(HttpClient);
    http = TestBed.inject(HttpTestingController);
  }

  afterEach(() => {
    http.verify();
    document.querySelectorAll('base').forEach((base) => base.remove());
  });

  it('leaves requests as they are at the root of an address', () => {
    start();
    client.get('/api/v1/sbp/refs').subscribe();
    http.expectOne('/api/v1/sbp/refs').flush([]);
  });

  it('sends every request of the program under the folder it is served from', () => {
    serveFrom('/acme/');
    start();
    client.get('/api/v1/sbp/refs').subscribe();
    client.get('https://other.example.test/feed').subscribe();
    http.expectOne('/acme/api/v1/sbp/refs').flush([]);
    http.expectOne('https://other.example.test/feed').flush([]);
  });

  it('lets the interceptors before it see the path the program means', () => {
    serveFrom('/acme/');
    start();
    client.post('/api/v1/sbp/refs', {}).subscribe();
    client.post('/api/v1/auth/login', {}).subscribe();
    // A change gets its repeat-safe key, a sign-in does not: the key rule still reads '/api/v1/…'.
    expect(http.expectOne('/acme/api/v1/sbp/refs').request.headers.has('Idempotency-Key')).toBe(true);
    expect(http.expectOne('/acme/api/v1/auth/login').request.headers.has('Idempotency-Key')).toBe(false);
  });

  it('still tells a lost session by the address the browser reports', () => {
    serveFrom('/acme/');
    expect(isSessionBound('https://cms.example.test/acme/api/v1/sbp/refs?limit=1')).toBe(true);
    expect(isSessionBound('https://cms.example.test/acme/api/v1/auth/login')).toBe(false);
    expect(isSessionBound('/api/v1/sbp/refs')).toBe(true);
    start();
  });
});

/**
 * An address of the server written into a link, a new window or an event stream never passes the interceptor:
 * under a folder it would reach the installation at the root of the address. Such a line must use the helper.
 */
describe('addresses of the server outside HttpClient', () => {
  const ROOT = path.resolve(process.cwd(), 'src', 'app');
  /** Files whose '/api/v1' text is a request through HttpClient, a path rule or a description. */
  const THROUGH_HTTP_CLIENT = new Set([
    'core/api/openapi.d.ts',
    'core/http/idempotency-key.interceptor.ts',
    'core/http/session-bound.ts',
    'core/services/api.service.ts',
    'core/services/i18n.service.ts',
    'features/analytics/analytics.api.ts',
    'shared/ui/file-upload.api.ts',
  ]);

  function sources(dir: string, found: string[] = []): string[] {
    for (const entry of readdirSync(dir, { withFileTypes: true })) {
      const full = path.join(dir, entry.name);
      if (entry.isDirectory()) sources(full, found);
      else if (/\.(ts|html)$/.test(entry.name) && !entry.name.endsWith('.spec.ts')) found.push(full);
    }
    return found;
  }

  it('go through underBasePath', () => {
    const literal = /['"`]\/api\/v1[/'"`$?]/;
    // A new window, an event stream, a change of the page address, and a link or a source written into a template.
    const opened =
      /(window\.open|new EventSource|location\.(assign|replace))\(\s*['"`]\/|location\.href\s*=\s*['"`]\/|\s\[?(href|src|action)\]?="'?\/[a-zA-Z]/;
    const problems: string[] = [];
    for (const file of sources(ROOT)) {
      const name = path.relative(ROOT, file).split(path.sep).join('/');
      const lines = readFileSync(file, 'utf8').split(/\r?\n/);
      lines.forEach((line, index) => {
        const text = line.trim();
        if (text.startsWith('*') || text.startsWith('//') || text.startsWith('/*')) return;
        const direct = opened.test(line) || (literal.test(line) && !THROUGH_HTTP_CLIENT.has(name));
        // The helper call may open on the line above a long address.
        const helped = line.includes('underBasePath(') || (lines[index - 1] ?? '').includes('underBasePath(');
        if (direct && !helped) problems.push(`${name}:${index + 1}: ${text}`);
      });
    }
    expect(problems).toEqual([]);
  });
});
