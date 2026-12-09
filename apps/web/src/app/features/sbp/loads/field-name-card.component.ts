import { ChangeDetectionStrategy, Component, Signal, inject } from '@angular/core';
import { TranslatePipe } from '@core/services/i18n.service';
import { SMTButtonComponent } from '@shared/ui-kit/components/button';
import { SMT_DRAWER_DATA, SMT_DRAWER_REF } from '@shared/ui-kit/components/drawer';
import { SMTControlComponent } from '@shared/ui-kit/components/forms/control';
import { SMTInputComponent } from '@shared/ui-kit/components/forms/input';

/** What the panel of the name of a field is opened with. The page of links owns the name and saves it. */
export interface SbpFieldNameCardData {
  letters: string;
  /** The name of the column in the file. */
  fileName: string;
  /** The name of the book the column points at. */
  book: string;
  /** The name of the field as it stands on the page now. */
  name: Signal<string>;
  /** The name the field goes by when a person gives none. */
  byDefault: string;
  /** The names already given to fields of the book. */
  given: string[];
  busy: Signal<boolean>;
  change: (name: string) => void;
}

/**
 * "Set up the column" over the links of a loaded file: the name of the field of reports and what the column is.
 * The other settings of a column belong to the step of the columns of a file that is not loaded yet; the name is
 * kept by the page of links with its own "save".
 */
@Component({
  selector: 'app-sbp-field-name-card',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [TranslatePipe, SMTButtonComponent, SMTControlComponent, SMTInputComponent],
  templateUrl: './field-name-card.component.html',
  styleUrl: '../sbp.css',
})
export class SbpFieldNameCardComponent {
  protected readonly data = inject<SbpFieldNameCardData>(SMT_DRAWER_DATA);
  private readonly drawerRef = inject(SMT_DRAWER_REF);

  protected onName(event: Event): void {
    const name = (event.target as HTMLInputElement).value.trim();
    if (name !== this.data.name()) this.data.change(name);
  }

  protected done(): void {
    this.drawerRef.close();
  }
}
