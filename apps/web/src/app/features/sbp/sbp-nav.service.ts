import { Injectable, computed, effect, inject, untracked } from '@angular/core';
import { ModuleService } from '@core/services/module.service';
import { PermissionService } from '@core/services/permission.service';
import { NavItem, NavSection } from '@layout/app-shell/app-shell.models';
import { SbpRefsStore } from './sbp-refs.store';

/** The id of the "reference books" menu item: its submenu is open from the start. */
export const SBP_REFS_NAV_ID = 'sbp-refs';

/**
 * The menu section of module sbp: reference books (a submenu with one item per book and "new book" last), data
 * and reports. Shown to whoever may view the books while the module is switched on. The application provides
 * the service at start (main.ts); a shell built without it simply has no such section.
 */
@Injectable()
export class SbpNavService {
  private readonly permissions = inject(PermissionService);
  private readonly modules = inject(ModuleService);
  private readonly store = inject(SbpRefsStore);

  readonly section = computed<NavSection>(() => {
    const books: NavItem[] = this.store.refs().map((ref) => ({
      id: `sbp-ref-${ref.id}`,
      route: `/sbp/refs/${ref.id}`,
      label: ref.name,
      icon: 'list_alt',
      permission: this.canView,
    }));
    const children: NavItem[] = [
      ...books,
      {
        id: 'sbp-refs-all',
        route: '/sbp/refs',
        labelKey: 'sbp.nav.refs_all',
        icon: 'inventory_2',
        exact: true,
        permission: this.canView,
      },
      {
        id: 'sbp-ref-new',
        route: '/sbp/refs/new',
        labelKey: 'sbp.nav.ref_new',
        icon: 'add',
        permission: this.canCreate,
      },
    ];
    return {
      id: 'sbp',
      titleKey: 'sbp.nav.section',
      items: [
        { id: SBP_REFS_NAV_ID, labelKey: 'sbp.nav.refs', icon: 'menu_book', permission: this.canView, children },
        {
          id: 'sbp-data',
          route: '/sbp/data',
          labelKey: 'sbp.nav.data',
          icon: 'upload_file',
          permission: this.canViewLoads,
        },
        {
          id: 'sbp-reports',
          route: '/sbp/reports',
          labelKey: 'sbp.nav.reports',
          icon: 'table_chart',
          permission: this.canViewReports,
        },
      ],
    };
  });

  private readonly canView = (): boolean => this.permissions.canView('sbp.refs') && this.modules.isModuleActive('sbp');
  private readonly canCreate = (): boolean => this.canView() && this.permissions.canCreate('sbp.refs');
  private readonly canViewLoads = (): boolean =>
    this.permissions.canView('sbp.loads') && this.modules.isModuleActive('sbp');
  private readonly canViewReports = (): boolean =>
    this.permissions.canView('sbp.reports') && this.modules.isModuleActive('sbp');

  constructor() {
    // The submenu lists the books, so they are read as soon as the person is known to see them.
    effect(() => {
      if (this.canView()) {
        untracked(() => this.store.ensureLoaded());
      }
    });
  }
}
