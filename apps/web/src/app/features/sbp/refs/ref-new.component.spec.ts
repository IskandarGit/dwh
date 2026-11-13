import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { SbpRefsApiService } from '../sbp-refs.api';
import { aRef, settle, textOf } from '../sbp-testing';
import { SbpRefNewComponent } from './ref-new.component';

const inWindow = (id: string) => document.body.querySelector<HTMLElement>(`[data-testid="${id}"]`);
const submit = () => inWindow('sbp-new-actions')?.querySelector<HTMLElement>('[data-testid="form-submit"]');

async function render() {
  const api = { list: vi.fn(() => of([])), create: vi.fn(() => of(aRef({ id: 5, name: 'Филиал' }))) };
  TestBed.configureTestingModule({
    imports: [SbpRefNewComponent],
    providers: [provideRouter([]), { provide: SbpRefsApiService, useValue: api }],
  });
  const fixture = TestBed.createComponent(SbpRefNewComponent);
  const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
  await settle(fixture);
  return { fixture, api, navigate };
}

function typeName(text: string): void {
  const name = inWindow('sbp-new-name') as HTMLInputElement;
  name.value = text;
  name.dispatchEvent(new Event('input', { bubbles: true }));
}

describe('SbpRefNewComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('shows its three steps in the step bar of the kit and the name as a required field', async () => {
    await render();

    const steps = [...(inWindow('sbp-new-steps')?.querySelectorAll('.smt-stepper__step') ?? [])];
    expect(steps.map((step) => textOf(step.querySelector('.smt-stepper__label')))).toEqual([
      'Название',
      'Колонки',
      'Строки',
    ]);
    expect(steps[0].getAttribute('aria-current')).toBe('step');
    expect(inWindow('sbp-new')?.querySelector('.smt-control__required')).not.toBeNull();
  });

  it('does not leave the first step without a name', async () => {
    const { fixture } = await render();

    submit()?.click();
    await settle(fixture);

    expect(inWindow('sbp-new-errors')?.tagName).toBe('SMT-ALERT');
    expect(inWindow('sbp-struct-table')).toBeNull();
  });

  it('saves the book on leaving the columns step and offers to fill its rows', async () => {
    const { fixture, api } = await render();

    typeName('Филиал');
    submit()?.click();
    await settle(fixture);
    expect(inWindow('sbp-struct-table')).not.toBeNull();
    expect(inWindow('sbp-new-back')?.classList.contains('smt-button')).toBe(true);

    submit()?.click();
    await settle(fixture);

    expect(api.create).toHaveBeenCalledWith(expect.objectContaining({ name: 'Филиал' }));
    expect(textOf(inWindow('sbp-new-saved'))).toContain('Филиал');
    expect(textOf(submit())).toBe('Готово');
  });

  it('puts the step bar back when a step that may not be opened yet is clicked', async () => {
    const { fixture } = await render();

    inWindow('sbp-new-steps')?.querySelector<HTMLElement>('[data-step="3"]')?.click();
    await settle(fixture);
    await settle(fixture);

    const current = inWindow('sbp-new-steps')?.querySelector('[aria-current="step"]');
    expect(current?.getAttribute('data-step')).toBe('1');
  });

  it('goes back to the list when the window is closed before the book is saved', async () => {
    const { fixture, navigate } = await render();

    inWindow('sbp-new-actions')?.querySelector<HTMLElement>('[data-testid="form-cancel"]')?.click();
    await settle(fixture);

    expect(navigate).toHaveBeenCalledWith(['/sbp/refs']);
  });
});
