import { Signal, TemplateRef } from '@angular/core';
import { SMTSelectOption } from '@shared/ui-kit/components/forms/select';
import { TableConfig } from '@shared/ui-kit/components/table/table.types';
import { SbpColumn, SbpRow } from '../sbp-refs.api';
import { SbpLinkOption } from './sbp-ref-draft';

/** The words the table of rows needs in the language of the screen. */
export interface SbpRowsLabels {
  title: string;
  code: string;
  name: string;
}

/** The words of the table of rows: its title and the headers of the code and of the name. */
export function rowsLabels(i18n: { translate(key: string): string }): SbpRowsLabels {
  return {
    title: i18n.translate('sbp.rows.title'),
    code: i18n.translate('sbp.struct.code'),
    name: i18n.translate('sbp.struct.name'),
  };
}

/**
 * The rows of a reference book as the table of the kit shows them: the code (drawn by a template of the page), the
 * name (the own one, or the one the links of the row give it) and every own column of the book. An empty cell is
 * shown as a dash.
 */
export function rowsTableConfig(
  columns: SbpColumn[],
  cell: (column: SbpColumn, row: SbpRow) => string,
  labels: SbpRowsLabels,
  codeCell: Signal<TemplateRef<unknown>>,
): TableConfig<SbpRow> {
  const text = (value: string): { type: 'primitive'; value: string } => ({ type: 'primitive', value });
  const own = columns.map((column) => ({
    key: `c${column.id}`,
    info: {
      header: text(column.name),
      content: { type: 'primitive' as const, value: (row: SbpRow) => cell(column, row) || '—' },
    },
  }));
  return {
    trackBy: (_index, row) => row.id,
    ariaLabel: labels.title,
    layout: 'fit',
    columns: {
      code: { header: text(labels.code), content: { type: 'templateRef', value: codeCell }, width: '20%' },
      // A row without a name of its own is shown by the name its links and its suffix give it.
      name: { header: text(labels.name), content: { type: 'primitive', value: (row) => row.name || row.label } },
      ...Object.fromEntries(own.map((entry) => [entry.key, entry.info])),
    },
    columnsOrder: ['code', 'name', ...own.map((entry) => entry.key)],
  };
}

/** What the select of a "choice" or a link column offers, by column id. */
export function cellSelectOptions(
  columns: SbpColumn[],
  links: Record<string, SbpLinkOption[]>,
  unnamed: string,
): Record<number, SMTSelectOption<string>[]> {
  return Object.fromEntries(
    columns.map((column) => [
      column.id,
      column.type === 'ref'
        ? (links[column.id] ?? []).map((row) => ({ id: row.code, label: `${row.code} — ${row.name || unnamed}` }))
        : column.choices.map((choice) => ({ id: choice, label: choice })),
    ]),
  );
}
