import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, Router, RouterStateSnapshot } from '@angular/router';
import { firstValueFrom, Observable } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import { routes } from '@app/app.routes';
import { homeGuard, homeUrl, PermissionService } from './permission.service';

describe('PermissionService', () => {
  function service(permissions: string[]): PermissionService {
    TestBed.configureTestingModule({ providers: [PermissionService] });
    const permissionService = TestBed.inject(PermissionService);
    permissionService.setPermissions(permissions);
    return permissionService;
  }

  it('checks form codes of the module rule (ADR-0028)', () => {
    const permissions = service(['md.users.view', 'webhook.subscriptions.*', 'search.view']);

    expect(permissions.canView('md.users')).toBe(true);
    expect(permissions.canCreate('md.users')).toBe(false);
    expect(permissions.canManage('webhook.subscriptions')).toBe(true);
    expect(permissions.hasPermissionKey('search.view')).toBe(true);
    expect(permissions.hasPermissionKey('search')).toBe(false);
  });

  it('opens nothing for a form code of the previous release (ADR-0028)', () => {
    const permissions = service(['iam.org_units.assign', 'platform.settings.*']);

    expect(permissions.hasPermission('md.org_units', 'assign')).toBe(false);
    expect(permissions.hasPermission('md.settings', 'update')).toBe(false);
  });

  it('does not treat an old code as current', () => {
    const permissions = service(['md.users.view']);

    expect(permissions.canView('iam.users')).toBe(false);
  });

  it('lets the administrator wildcard open everything', () => {
    expect(service(['*.*']).hasPermission('upl.sources', 'publish')).toBe(true);
  });

  it.each([
    [['*.*'], '/tasks'],
    [['tasks.items.view', 'sbp.refs.view'], '/tasks'],
    [['sbp.refs.view', 'sbp.loads.view', 'sbp.reports.view'], '/sbp/refs'],
    [['sbp.loads.view', 'sbp.reports.view'], '/sbp/data'],
    [['sbp.reports.view'], '/sbp/reports'],
    [['md.profile.view'], '/tasks'],
    [[], '/tasks'],
  ])('names the first page of a person with rights %j as %s', (rights, home) => {
    expect(homeUrl(service(rights))).toBe(home);
  });
});

describe('homeGuard', () => {
  function run(rights: string[]): unknown {
    TestBed.configureTestingModule({
      providers: [PermissionService, { provide: Router, useValue: { parseUrl: (url: string) => `redirect:${url}` } }],
    });
    TestBed.inject(PermissionService).setPermissions(rights);
    return TestBed.runInInjectionContext(() => homeGuard({} as ActivatedRouteSnapshot, {} as RouterStateSnapshot));
  }

  it('opens the tasks for a person who may see them', () => {
    expect(run(['tasks.items.view', 'sbp.refs.view'])).toBe(true);
  });

  it('takes a person without the tasks to the first section they may open', () => {
    expect(run(['sbp.loads.view', 'sbp.reports.view'])).toBe('redirect:/sbp/data');
  });

  it('leaves a person with no section at the tasks address', () => {
    expect(run(['md.profile.view'])).toBe(true);
  });

  it('waits for the rights of a person who has just signed in before it chooses the page', async () => {
    const pending = run([]) as Observable<unknown>;
    const chosen = firstValueFrom(pending);
    TestBed.inject(PermissionService).setPermissions(['md.profile.view', 'sbp.refs.view']);
    TestBed.tick();

    expect(await chosen).toBe('redirect:/sbp/refs');
  });

  it('lets a person whose rights never come go on to the tasks after the wait', async () => {
    vi.useFakeTimers();
    try {
      const chosen = firstValueFrom(run([]) as Observable<unknown>);
      await vi.advanceTimersByTimeAsync(5000);

      expect(await chosen).toBe(true);
    } finally {
      vi.useRealTimers();
    }
  });

  it('guards the tasks address of the application', () => {
    const tasks = routes
      .find((route) => route.path === '')
      ?.children?.find((route) => route.canActivate?.includes(homeGuard));
    expect(tasks?.matcher).toBeTypeOf('function');
  });
});
