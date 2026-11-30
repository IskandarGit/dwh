import { Routes, UrlMatcher } from '@angular/router';
import { moduleActiveGuard } from '@core/guards/module-active.guard';
import { permissionGuard } from '@core/services/permission.service';

/** `/sbp/refs/:id` with a numeric id: the page of one reference book. */
export const sbpRefMatcher: UrlMatcher = (segments) => {
  if (segments.length !== 3 || segments[0].path !== 'sbp' || segments[1].path !== 'refs') return null;
  if (!/^[1-9]\d{0,18}$/.test(segments[2].path)) return null;
  return { consumed: segments, posParams: { id: segments[2] } };
};

/** `/sbp/data/upload/:id` with a numeric id: the wizard of one load. Anything else there is no page of ours. */
export const sbpLoadMatcher: UrlMatcher = (segments) => {
  if (segments.length !== 4 || segments[0].path !== 'sbp' || segments[1].path !== 'data') return null;
  if (segments[2].path !== 'upload' || !/^[1-9]\d{0,15}$/.test(segments[3].path)) return null;
  return { consumed: segments, posParams: { id: segments[3] } };
};

/** `/sbp/data/links/:id` with a numeric id: the links of one loaded file to the reference books. */
export const sbpLinksMatcher: UrlMatcher = (segments) => {
  if (segments.length !== 4 || segments[0].path !== 'sbp' || segments[1].path !== 'data') return null;
  if (segments[2].path !== 'links' || !/^[1-9]\d{0,15}$/.test(segments[3].path)) return null;
  return { consumed: segments, posParams: { id: segments[3] } };
};

const canView = [moduleActiveGuard('sbp'), permissionGuard('sbp.refs', 'view')];
const canViewLoads = [moduleActiveGuard('sbp'), permissionGuard('sbp.loads', 'view')];
const canEditLoads = [moduleActiveGuard('sbp'), permissionGuard('sbp.loads', 'edit')];
const canViewReports = [moduleActiveGuard('sbp'), permissionGuard('sbp.reports', 'view')];

/** The screens of module sbp: reference books, data loads and reports. */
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
    canActivate: canViewLoads,
    loadComponent: () => import('./loads/data-list.component').then((m) => m.SbpDataListComponent),
  },
  {
    path: 'sbp/data/upload',
    pathMatch: 'full',
    canActivate: canEditLoads,
    loadComponent: () => import('./loads/upload.component').then((m) => m.SbpUploadComponent),
  },
  {
    matcher: sbpLoadMatcher,
    // A person who may only look opens a loaded load: its card and its check; the wizard itself sends a draft back.
    canActivate: canViewLoads,
    loadComponent: () => import('./loads/upload.component').then((m) => m.SbpUploadComponent),
  },
  {
    matcher: sbpLinksMatcher,
    canActivate: canViewLoads,
    loadComponent: () => import('./loads/load-links.component').then((m) => m.SbpLoadLinksComponent),
  },
  {
    path: 'sbp/reports',
    pathMatch: 'full',
    canActivate: canViewReports,
    loadComponent: () => import('./reports/reports.component').then((m) => m.SbpReportsComponent),
  },
];
