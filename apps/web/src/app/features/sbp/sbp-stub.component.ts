import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { map } from 'rxjs';
import { TranslatePipe } from '@core/services/i18n.service';
import { UiPageHeaderComponent } from '@shared/ui/ui-page-header.component';

/** The place of a screen of module sbp that is not built yet: "data" and "reports" come with the next steps. */
@Component({
  selector: 'app-sbp-stub',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [TranslatePipe, UiPageHeaderComponent],
  template: `
    <div class="sbp-page">
      <ui-page-header [title]="titleKey() | t" />
      <div class="sbp-empty" data-testid="sbp-stub">
        <span class="material-symbols-outlined sbp-empty__icon" aria-hidden="true">{{ icon() }}</span>
        <p class="sbp-muted">{{ 'sbp.stub.text' | t }}</p>
      </div>
    </div>
  `,
  styleUrl: './sbp.css',
})
export class SbpStubComponent {
  private readonly data = toSignal(inject(ActivatedRoute).data, { initialValue: {} as Record<string, unknown> });

  protected readonly titleKey = toSignal(
    inject(ActivatedRoute).data.pipe(map((data) => String(data['titleKey'] ?? 'sbp.module.name'))),
    { initialValue: 'sbp.module.name' },
  );

  protected icon(): string {
    return String(this.data()['icon'] ?? 'construction');
  }
}
