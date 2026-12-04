import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { describe, expect, it } from 'vitest';
import { allByTestId, byTestId } from '../sbp-testing';
import { SbpStructureDraft, emptyStructureDraft, newColumnDraft } from './sbp-ref-draft';
import { SbpStructureEditorComponent } from './structure-editor.component';

function render(draft: SbpStructureDraft, disabled = false) {
  TestBed.configureTestingModule({ imports: [SbpStructureEditorComponent] });
  const fixture = TestBed.createComponent(SbpStructureEditorComponent);
  fixture.componentRef.setInput('draft', draft);
  fixture.componentRef.setInput('targets', [{ id: 5, name: 'Район' }]);
  fixture.componentRef.setInput('disabled', disabled);
  fixture.detectChanges();
  return fixture;
}

describe('SbpStructureEditorComponent', () => {
  it('draws the columns in the table standard with the controls of the kit, no native control', () => {
    const fixture = render({ ...emptyStructureDraft(), columns: [{ ...newColumnDraft(), name: 'Область' }] });
    const root = fixture.nativeElement as HTMLElement;

    expect(root.querySelector('.table-card .table-scroll table')).not.toBeNull();
    expect(root.querySelectorAll('select, textarea, label').length).toBe(0);
    expect(root.querySelectorAll('smt-input').length).toBeGreaterThanOrEqual(3);
    expect(root.querySelectorAll('smt-select').length).toBe(1);
    expect(allByTestId(fixture, 'sbp-struct-col').length).toBe(1);
  });

  it('offers the plain kinds and a link to every other book', () => {
    const fixture = render({ ...emptyStructureDraft(), columns: [newColumnDraft()] });
    const select = fixture.debugElement.query(By.css('[data-testid="sbp-struct-col-type"]'));
    const options = select.componentInstance.options() as { id: string; label: string }[];

    expect(options.map((option) => option.id)).toEqual(['text', 'number', 'date', 'bool', 'choice', 'code', 'ref:5']);
    expect(options.find((option) => option.id === 'code')?.label).toBe('другой вид кода');
    expect(options.at(-1)?.label).toContain('Район');

    select.triggerEventHandler('valueChange', 'ref:5');
    fixture.detectChanges();
    const column = fixture.componentInstance.draft().columns[0];
    expect([column.type, column.targetRefId]).toEqual(['ref', 5]);
  });

  it('adds a column, hides a saved one and returns it', () => {
    const saved = { ...newColumnDraft(), id: 4, name: 'Область' };
    const fixture = render({ ...emptyStructureDraft(), columns: [saved] });

    byTestId(fixture, 'sbp-struct-add-col')?.click();
    fixture.detectChanges();
    expect(allByTestId(fixture, 'sbp-struct-col').length).toBe(2);

    allByTestId(fixture, 'sbp-struct-col-hide')[0].click();
    fixture.detectChanges();
    expect(fixture.componentInstance.draft().columns[0].hidden).toBe(true);
    expect(byTestId(fixture, 'sbp-struct-hidden')?.querySelector('smt-tag')).not.toBeNull();

    byTestId(fixture, 'sbp-struct-col-unhide')?.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.draft().columns[0].hidden).toBe(false);
  });

  it('shows the columns without the actions to a person who may not change the book', () => {
    const fixture = render(
      { ...emptyStructureDraft(), columns: [{ ...newColumnDraft(), id: 4, name: 'Область' }] },
      true,
    );

    expect(byTestId(fixture, 'sbp-struct-add-col')).toBeNull();
    expect(byTestId(fixture, 'sbp-struct-col-hide')).toBeNull();
  });
});
