import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { SMTDrawerService } from '@shared/ui-kit/components/drawer';
import { SbpLinksView, SbpLoadsApiService } from '../sbp-loads.api';
import { allByTestId, byTestId, permissions, settle, textOf } from '../sbp-testing';
import { SbpFieldNameCardComponent, SbpFieldNameCardData } from './field-name-card.component';
import { SbpLoadLinksComponent } from './load-links.component';

const VIEW: SbpLinksView = {
  loadId: 7,
  revision: 3,
  fileName: 'TEST.xlsx',
  sheet: 'TEST',
  forms: 2,
  columns: [{ letters: 'C', name: 'TEST office', bookId: 1, field: 'Office', links: [] }],
  texts: [
    { letters: 'X', name: 'TEST note', inReports: true },
    { letters: 'F', name: 'TEST person', inReports: false },
  ],
  books: [
    {
      id: 1,
      name: 'Office',
      fieldName: 'Office',
      names: ['Office'],
      links: [
        { key: '11', name: 'District', target: 2 },
        { key: '12', name: 'Head office', target: 1 },
      ],
    },
    {
      id: 2,
      name: 'District',
      fieldName: 'District',
      names: ['District'],
      links: [{ key: '21', name: 'Region', target: 3 }],
    },
    { id: 3, name: 'Region', fieldName: 'Region', names: ['Region'], links: [] },
  ],
  fields: [
    { name: 'Office', book: 'Office', ways: ['C «TEST office»'] },
    { name: 'TEST note', book: '', ways: ['X «TEST note»'] },
  ],
};

async function render(allowed = true, saved: SbpLinksView | null = VIEW, read: SbpLinksView = VIEW) {
  const api = {
    links: vi.fn(() => of(read)),
    setLinks: vi.fn(() => (saved ? of(saved) : throwError(() => ({ status: 400, detail: 'TEST refused' })))),
  };
  const panel = { close: vi.fn(), afterClosed: vi.fn(() => of(undefined)), componentInstance: null };
  const drawer = { open: vi.fn((_component: unknown, _config: { data: SbpFieldNameCardData }) => panel) };
  TestBed.configureTestingModule({
    imports: [SbpLoadLinksComponent],
    providers: [
      provideRouter([]),
      permissions(allowed),
      { provide: SMTDrawerService, useValue: drawer },
      { provide: SbpLoadsApiService, useValue: api },
      { provide: ActivatedRoute, useValue: { paramMap: of(convertToParamMap({ id: '7' })) } },
    ],
  });
  const fixture = TestBed.createComponent(SbpLoadLinksComponent);
  await settle(fixture);
  const mark = async (way: string, on = true) => {
    fixture.debugElement
      .query(By.css(`[data-way="${way}"] [data-testid="sbp-links-mark"]`))
      .triggerEventHandler('smtCheckedChange', on);
    await settle(fixture);
  };
  const name = async (way: string, value: string) => {
    fixture.debugElement
      .query(By.css(`[data-way="${way}"] smt-input`))
      .triggerEventHandler('change', { target: { value } });
    await settle(fixture);
  };
  return { fixture, api, mark, name, drawer };
}

describe('SbpLoadLinksComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('draws a column of the file with its book and only the direct links of the book', async () => {
    const { fixture, api } = await render();

    expect(api.links).toHaveBeenCalledWith(7);
    expect(textOf(byTestId(fixture, 'sbp-links-file'))).toContain('TEST.xlsx');
    expect(textOf(byTestId(fixture, 'sbp-links-col-name'))).toContain('TEST office');
    expect(allByTestId(fixture, 'sbp-links-link').map((link) => link.dataset['way'])).toEqual(['11', '12']);
    expect(byTestId(fixture, 'sbp-links-further')).toBeNull();
    expect(textOf(byTestId(fixture, 'sbp-links-about'))).toContain('2');
  });

  it('only shows the name of the field of a column; "change" opens the panel with the name alone, and "save" keeps it', async () => {
    const { fixture, api, drawer } = await render();

    const shown = byTestId(fixture, 'sbp-links-field') as HTMLElement;
    expect(textOf(shown)).toBe('Office');
    expect(shown.closest('[data-testid="sbp-links-col"]')?.querySelector('.sbp-links__line smt-input')).toBeNull();
    expect((byTestId(fixture, 'sbp-links-save') as HTMLButtonElement).disabled).toBe(true);

    byTestId(fixture, 'sbp-links-edit-name')?.click();
    await settle(fixture);
    expect(drawer.open).toHaveBeenCalledTimes(1);
    const [component, config] = drawer.open.mock.calls[0];
    expect(component).toBe(SbpFieldNameCardComponent);
    expect(config.data.letters).toBe('C');
    expect(config.data.fileName).toBe('TEST office');
    expect(config.data.book).toBe('Office');
    expect(config.data.name()).toBe('Office');

    config.data.change('TEST issuing office');
    await settle(fixture);
    expect(config.data.name()).toBe('TEST issuing office');
    expect(textOf(byTestId(fixture, 'sbp-links-field'))).toBe('TEST issuing office');
    const save = byTestId(fixture, 'sbp-links-save') as HTMLButtonElement;
    expect(save.disabled).toBe(false);
    save.click();
    await settle(fixture);
    expect(api.setLinks).toHaveBeenCalledTimes(1);
    expect(JSON.stringify(api.setLinks.mock.calls[0])).toContain('"field":"TEST issuing office"');
  });

  it('opens the links of the next book by "further", only at a marked link', async () => {
    const { fixture, mark } = await render();

    await mark('11');
    byTestId(fixture, 'sbp-links-further')!.click();
    await settle(fixture);

    expect(allByTestId(fixture, 'sbp-links-link').map((link) => link.dataset['way'])).toEqual(['11', '11>21', '12']);
  });

  it('does not offer a link of a book to itself again under that very link', async () => {
    const { fixture, mark } = await render();

    await mark('12');
    byTestId(fixture, 'sbp-links-further')!.click();
    await settle(fixture);

    expect(allByTestId(fixture, 'sbp-links-link').map((link) => link.dataset['way'])).toEqual(['11', '12', '12>11']);
  });

  it('has no "further" at a link of a book to itself when the book has no other link', async () => {
    const lone: SbpLinksView = {
      ...VIEW,
      books: [{ ...VIEW.books[0], links: [{ key: '12', name: 'Head office', target: 1 }] }],
    };
    const { fixture, mark } = await render(true, VIEW, lone);

    await mark('12');

    expect(allByTestId(fixture, 'sbp-links-link').map((link) => link.dataset['way'])).toEqual(['12']);
    expect(byTestId(fixture, 'sbp-links-further')).toBeNull();
  });

  it('does not keep a way whose last marked step has no name, and says where', async () => {
    const { fixture, api, mark } = await render();

    await mark('11');
    byTestId(fixture, 'sbp-links-save')!.click();
    await settle(fixture);

    expect(api.setLinks).not.toHaveBeenCalled();
    expect(byTestId(fixture, 'sbp-links-missing')).not.toBeNull();
    expect(byTestId(fixture, 'sbp-links-errors')).not.toBeNull();
  });

  it('keeps the named ways: a step that only leads on goes without a name', async () => {
    const { fixture, api, mark, name } = await render();

    await mark('11');
    byTestId(fixture, 'sbp-links-further')!.click();
    await settle(fixture);
    await mark('11>21');
    await name('11>21', 'Region of the office');
    await mark('12');
    await name('12', 'Head office of the bank');
    byTestId(fixture, 'sbp-links-save')!.click();
    await settle(fixture);

    expect(api.setLinks).toHaveBeenCalledWith(7, [
      {
        letters: 'C',
        field: 'Office',
        links: [
          { hops: ['11', '21'], name: 'Region of the office' },
          { hops: ['12'], name: 'Head office of the bank' },
        ],
      },
    ]);
    expect(byTestId(fixture, 'sbp-links-saved')).not.toBeNull();
  });

  it('takes the steps after a link away with its mark', async () => {
    const { fixture, mark } = await render();

    await mark('11');
    byTestId(fixture, 'sbp-links-further')!.click();
    await settle(fixture);
    await mark('11>21');
    await mark('11', false);

    expect(allByTestId(fixture, 'sbp-links-link').map((link) => link.dataset['way'])).toEqual(['11', '12']);
  });

  it('lists the fields of the file: of a book, and a text column as it is', async () => {
    const { fixture } = await render();

    const rows = allByTestId(fixture, 'sbp-links-field-row').map((row) => textOf(row));
    expect(rows.length).toBe(2);
    expect(rows[0]).toContain('Office');
    expect(rows[1]).toContain('TEST note');
  });

  it('lists the text columns with their marks and sends only the marks a person changed', async () => {
    const { fixture, api } = await render();
    const marks = fixture.debugElement.queryAll(By.css('[data-testid="sbp-links-text"]'));

    expect(marks.map((mark) => (mark.nativeElement as HTMLElement).dataset['letters'])).toEqual(['X', 'F']);
    expect(byTestId(fixture, 'sbp-links-save')?.hasAttribute('disabled')).toBe(true);
    marks[1].triggerEventHandler('smtCheckedChange', true);
    marks[0].triggerEventHandler('smtCheckedChange', false);
    marks[0].triggerEventHandler('smtCheckedChange', true);
    await settle(fixture);
    byTestId(fixture, 'sbp-links-save')!.click();
    await settle(fixture);

    expect(api.setLinks).toHaveBeenCalledWith(7, [
      { letters: 'C', field: 'Office', links: [] },
      { letters: 'F', inReports: true },
    ]);
  });

  it('shows the words of the server when the links are refused', async () => {
    const { fixture, mark, name } = await render(true, null);

    await mark('12');
    await name('12', 'Head office');
    byTestId(fixture, 'sbp-links-save')!.click();
    await settle(fixture);

    expect(textOf(byTestId(fixture, 'sbp-links-errors'))).toContain('TEST refused');
  });

  it('gives a person who may only look no way to keep anything', async () => {
    const { fixture } = await render(false);

    expect(byTestId(fixture, 'sbp-links-save')).toBeNull();
  });
});
