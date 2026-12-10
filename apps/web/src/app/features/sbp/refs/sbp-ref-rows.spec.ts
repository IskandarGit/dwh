import { TemplateRef, signal } from '@angular/core';
import { describe, expect, it } from 'vitest';
import { SbpColumn, SbpRow } from '../sbp-refs.api';
import { cellSelectOptions, linkOptionsOf, rowsTableConfig } from './sbp-ref-rows';

const row = (name: string, vals: SbpRow['vals'] = {}, code = '1703'): SbpRow => ({
  id: 1,
  revision: 0,
  code,
  name,
  vals,
  labels: {},
});

const column = (id: number, type: SbpColumn['type'], hidden = false): SbpColumn =>
  ({ id, name: `TEST column ${id}`, type, hidden, choices: [], parts: [] }) as unknown as SbpColumn;

/** A book with a text column and two composite ones, the first of them hidden. */
const COLUMNS = [column(5, 'text'), column(6, 'composite', true), column(7, 'composite'), column(8, 'composite')];

const nameOf = (shown: SbpRow): unknown => {
  const config = rowsTableConfig(
    COLUMNS,
    () => '',
    { title: 'TEST rows', code: 'TEST code', name: 'TEST name' },
    signal(null as unknown as TemplateRef<unknown>),
  );
  const content = config.columns['name'].content as { value: (row: SbpRow) => unknown };
  return content.value(shown);
};

describe('rowsTableConfig', () => {
  it('shows a row by its own name', () => {
    expect(nameOf(row('TEST own', { '7': 'TEST place region' }))).toBe('TEST own');
  });

  it('shows a row without a name of its own by the first shown composite column that holds something', () => {
    expect(nameOf(row('', { '5': 'TEST text', '6': 'TEST hidden', '8': 'TEST place region' }))).toBe(
      'TEST place region',
    );
    expect(nameOf(row('', { '7': 'TEST first', '8': 'TEST second' }))).toBe('TEST first');
  });

  it('shows no name for a row that has neither a name nor a composite column filled', () => {
    expect(nameOf(row('', { '5': 'TEST text' }))).toBe('');
  });
});

describe('linkOptionsOf', () => {
  it('offers the rows of the linked book by the names they go by there', () => {
    const rows = [row('TEST own', {}, '01'), row('', { '7': 'TEST place region' }, '02'), row('', {}, '03')];
    expect(linkOptionsOf(rows, COLUMNS)).toEqual([
      { code: '01', name: 'TEST own' },
      { code: '02', name: 'TEST place region' },
      { code: '03', name: '' },
    ]);
  });
});

describe('cellSelectOptions', () => {
  it('offers the rows of the linked book by code and name, and says when a row has none', () => {
    const link = { id: 7, type: 'ref', choices: [] } as unknown as SbpColumn;
    const options = cellSelectOptions(
      [link],
      {
        7: [
          { code: '01', name: 'TEST place region' },
          { code: '02', name: '' },
        ],
      },
      'unnamed',
    );
    expect(options[7]).toEqual([
      { id: '01', label: '01 — TEST place region' },
      { id: '02', label: '02 — unnamed' },
    ]);
  });
});
