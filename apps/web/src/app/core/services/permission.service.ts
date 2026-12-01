import { inject, Injectable, Injector, signal } from '@angular/core';
import { toObservable } from '@angular/core/rxjs-interop';
import { CanActivateFn, Router } from '@angular/router';
import { filter, map, of, take, timeout } from 'rxjs';
import { MetaCacheState } from './meta-cache';

@Injectable({
  providedIn: 'root',
})
export class PermissionService {
  private readonly metaCache = inject(MetaCacheState);

  readonly permissions = signal<Set<string>>(new Set());
  readonly permissionVersion = signal<number>(1);

  setPermissions(perms: string[], version: number = 1) {
    const next = new Set(perms);
    this.changed(next, version);
    this.permissions.set(next);
    this.permissionVersion.set(version);
  }

  clear() {
    this.changed(new Set(), 1);
    this.permissions.set(new Set());
    this.permissionVersion.set(1);
  }

  hasPermission(form: string, action: string): boolean {
    const perms = this.permissions();
    if (perms.has('*.*')) {
      return true;
    }
    return perms.has(`${form}.${action}`) || perms.has(`${form}.*`);
  }

  /** Checks a `form.action` pair written as one key, e.g. `md.navigation.manage`. */
  hasPermissionKey(key: string): boolean {
    const dot = key.lastIndexOf('.');
    return dot > 0 && dot < key.length - 1 && this.hasPermission(key.slice(0, dot), key.slice(dot + 1));
  }

  canView(form: string): boolean {
    return this.hasPermission(form, 'view');
  }

  canCreate(form: string): boolean {
    return this.hasPermission(form, 'create');
  }

  canUpdate(form: string): boolean {
    return this.hasPermission(form, 'update');
  }

  canDelete(form: string): boolean {
    return this.hasPermission(form, 'delete');
  }

  canManage(form: string): boolean {
    return this.hasPermission(form, 'manage');
  }

  /** Other rights show other actions and fields: list and form descriptions are read again (plan 10/10, item 5.0). */
  private changed(next: ReadonlySet<string>, version: number): void {
    const now = this.permissions();
    if (version !== this.permissionVersion() || next.size !== now.size || [...next].some((key) => !now.has(key))) {
      this.metaCache.invalidate();
    }
  }
}

const TASKS_URL = '/tasks';

/** How long the first page waits for the rights of a person who has just signed in. */
const RIGHTS_WAIT_MS = 5000;

/** The sections a person lands on, in order: the form whose view right opens the section, and its address. */
const HOME_PAGES: readonly (readonly [string, string])[] = [
  ['tasks.items', TASKS_URL],
  ['sbp.refs', '/sbp/refs'],
  ['sbp.loads', '/sbp/data'],
  ['sbp.reports', '/sbp/reports'],
];

/**
 * The first page of a signed-in person: the tasks for those who may see them, otherwise the first section they may
 * open. A person with none of these rights keeps the tasks address.
 */
export function homeUrl(permissions: Pick<PermissionService, 'canView'>): string {
  return HOME_PAGES.find(([form]) => permissions.canView(form))?.[1] ?? TASKS_URL;
}

/**
 * Sign-in and an empty address lead to the tasks. A person who may not see the tasks would get an error page there,
 * so the tasks address takes them to the first section they may open instead.
 */
export const homeGuard: CanActivateFn = () => {
  const permissions = inject(PermissionService);
  const router = inject(Router);
  const decide = () => {
    const home = homeUrl(permissions);
    return home === TASKS_URL ? true : router.parseUrl(home);
  };
  // Right after sign-in the rights are still on their way: the session asks for them and navigates at once. The
  // choice waits for them; a person who really has none goes on to the tasks after the wait.
  const rights = permissions.permissions;
  if (!rights || rights().size > 0) {
    return decide();
  }
  return toObservable(rights, { injector: inject(Injector) }).pipe(
    filter((loaded) => loaded.size > 0),
    take(1),
    timeout({ first: RIGHTS_WAIT_MS, with: () => of(null) }),
    map(decide),
  );
};

export function permissionGuard(form: string, action: string = 'view'): CanActivateFn {
  return () => {
    const permissions = inject(PermissionService);
    const router = inject(Router);
    return permissions.hasPermission(form, action) ? true : router.createUrlTree(['/settings']);
  };
}
