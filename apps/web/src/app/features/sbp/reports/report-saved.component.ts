import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, input, output, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { I18nService, TranslatePipe } from '@core/services/i18n.service';
import { ReportSharingComponent } from '@shared/entity/report/report-sharing.component';
import { SMTAlertComponent } from '@shared/ui-kit/components/alert';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMTControlComponent } from '@shared/ui-kit/components/forms/control';
import { SMTInputComponent } from '@shared/ui-kit/components/forms/input';
import { SMTSelectComponent, SMTSelectOption } from '@shared/ui-kit/components/forms/select';
import { SMTDialogComponent, SMTDialogContentDirective, SMTModalService } from '@shared/ui-kit/components/modal';
import { SMTTagComponent } from '@shared/ui-kit/components/tag';
import { UiFormActionsComponent } from '@shared/ui/ui-form-actions.component';
import { SbpReportItem, SbpSavedReport, sharingPath } from './sbp-reports.api';

/** The longest name a report is saved under. */
const NAME_MAX = 200;

/**
 * The saved reports, above the layout: the list to open one from, whose the open report is and whether it is
 * shared, and what is done with it — save, save under a name, share with roles (the sharing window of the
 * platform), remove, start a new one, download the table as Excel.
 */
@Component({
  selector: 'app-sbp-report-saved',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    TranslatePipe,
    ReportSharingComponent,
    SMTAlertComponent,
    SMTButtonComponent,
    SMTControlComponent,
    SMTInputComponent,
    SMTSelectComponent,
    SMTDialogComponent,
    SMTDialogContentDirective,
    SMTTagComponent,
    UiFormActionsComponent,
  ],
  templateUrl: './report-saved.component.html',
  styleUrls: ['../sbp.css', './sbp-reports.css'],
})
export class SbpReportSavedComponent {
  private readonly i18n = inject(I18nService);
  private readonly modal = inject(SMTModalService);
  private readonly destroyRef = inject(DestroyRef);

  readonly reports = input<SbpReportItem[]>([]);
  /** The saved report that is open; null — the report on the screen is not saved yet. */
  readonly active = input<SbpSavedReport | null>(null);
  /** Whether the person may save reports of their own. */
  readonly canSave = input(false);
  /** Whether the person may share reports with roles: the right of the platform to change settings. */
  readonly canShare = input(false);
  /** Whether the report on the screen has a table to download. */
  readonly canExport = input(false);
  readonly busy = input(false);
  readonly exporting = input(false);
  /** Why the last save did not go through; empty — it did. */
  readonly saveError = input('');

  readonly opened = output<number>();
  readonly saved = output<string>();
  readonly removed = output<void>();
  readonly created = output<void>();
  readonly exported = output<void>();
  readonly shared = output<boolean>();

  protected readonly saveAsOpen = signal(false);
  protected readonly name = signal('');
  protected readonly nameError = signal('');

  protected readonly options = computed<SMTSelectOption<number>[]>(() =>
    this.reports().map((report) => ({
      id: report.id,
      label: report.name,
      subLabel: report.mine ? undefined : this.i18n.translate('sbp.reports.ui.by', { name: report.ownerName }),
    })),
  );

  protected readonly path = computed(() => {
    const report = this.active();
    return report ? sharingPath(report.id) : '';
  });

  /** A name the person already has a report under: saving writes over that report. */
  protected readonly overwrites = computed(() => {
    const name = this.name().trim().toLowerCase();
    return !!name && this.reports().some((report) => report.mine && report.name.toLowerCase() === name);
  });

  protected readonly nameMax = NAME_MAX;
  protected readonly formId = 'sbp-rpt-save-form';

  /** The page says the save went through: the window goes away. */
  done(): void {
    this.saveAsOpen.set(false);
  }

  protected pick(id: number | null): void {
    if (id !== null && id !== this.active()?.id) this.opened.emit(id);
  }

  protected openSaveAs(): void {
    this.name.set(this.active()?.name ?? '');
    this.nameError.set('');
    this.saveAsOpen.set(true);
  }

  protected closeSaveAs(): void {
    if (!this.busy()) this.saveAsOpen.set(false);
  }

  protected setName(value: unknown): void {
    this.name.set(value === null || value === undefined ? '' : String(value));
    this.nameError.set('');
  }

  protected submit(): void {
    const name = this.name().trim();
    if (!name) {
      this.nameError.set(this.i18n.translate('sbp.reports.ui.name_required'));
      return;
    }
    this.saved.emit(name);
  }

  protected saveActive(report: SbpSavedReport): void {
    this.saved.emit(report.name);
  }

  protected askRemove(report: SbpSavedReport): void {
    this.modal
      .confirm({
        message: this.i18n.translate('sbp.reports.ui.delete_confirm', { name: report.name }),
        yesLabel: this.i18n.translate('common.delete'),
        noLabel: this.i18n.translate('common.cancel'),
        destructive: true,
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((yes) => {
        if (yes) this.removed.emit();
      });
  }

  protected sharingChanged(sharing: { roleIds: readonly number[] }): void {
    this.shared.emit(sharing.roleIds.length > 0);
  }
}
