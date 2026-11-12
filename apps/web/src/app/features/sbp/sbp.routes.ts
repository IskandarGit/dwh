import { Routes, UrlMatcher } from '@angular/router';
import { moduleActiveGuard } from '@core/guards/module-active.guard';
import { permissionGuard } from '@core/services/permission.service';

/** `/sbp/refs/:id` with a numeric id: the page of one reference book. */
export const sbpRefMatcher: UrlMatcher = (segments) => {
  if (segments.length !== 3 || segments[0].path !== 'sbp' || segments[1].path !== 'refs') return null;
  if (!/^[1-9]\d{0,18}$/.test(segments[2].path)) return null;
  return { consumed: segments, posParams: { id: segments[2] } };
};

const canView = [moduleActiveGuard('sbp'), permissionGuard('sbp.refs', 'view')];

/** The screens of module sbp: reference books, and the places of "data" and "reports" that come next. */
export const SBP_ROUTES: Routes = [
  {
    path: 'sbp/refs',
    pathMatch: 'full',
    canActivate: canView,
    loadComponent: () => import('./refs/refs-list.component').then((m) => m.SbpRefsListComponent),
  },
  {
    path: 'sbp/refs/new',
    pathMatch: 'full',
    canActivate: [moduleActiveGuard('sbp'), permissionGuard('sbp.refs', 'create')],
    loadComponent: () => import('./refs/ref-new.component').then((m) => m.SbpRefNewComponent),
  },
  {
    matcher: sbpRefMatcher,
    canActivate: canView,
    loadComponent: () => import('./refs/ref-page.component').then((m) => m.SbpRefPageComponent),
  },
  {
    path: 'sbp/data',
    pathMatch: 'full',
    canActivate: canView,
    data: { titleKey: 'sbp.nav.data', icon: 'upload_file' },
    loadComponent: () => import('./sbp-stub.component').then((m) => m.SbpStubComponent),
  },
  {
    path: 'sbp/reports',
    pathMatch: 'full',
    canActivate: canView,
    data: { titleKey: 'sbp.nav.reports', icon: 'table_chart' },
    loadComponent: () => import('./sbp-stub.component').then((m) => m.SbpStubComponent),
  },
];
