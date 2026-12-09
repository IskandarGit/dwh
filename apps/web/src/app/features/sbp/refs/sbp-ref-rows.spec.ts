import { TemplateRef, signal } from '@angular/core';
import { describe, expect, it } from 'vitest';
import { SbpColumn, SbpRow } from '../sbp-refs.api';
import { cellSelectOptions, rowsTableConfig } from './sbp-ref-rows';

const row = (name: string, label: string): SbpRow => ({
  id: 1,
  revision: 0,
  code: '1703',
  name,
  label,
  vals: {},
  labels: {},
});

const nameOf = (shown: SbpRow): unknown => {
  const config = rowsTableConfig(
    [],
    () => '',
    { title: 'TEST rows', code: 'TEST code', name: 'TEST name' },
    signal(null as unknown as TemplateRef<unknown>),
  );
  const content = config.columns['name'].content as { value: (row: SbpRow) => unknown };
  return content.value(shown);
};

describe('rowsTableConfig', () => {
  it('shows a row by its own name', () => {
    expect(nameOf(row('TEST own', 'TEST own suffix'))).toBe('TEST own');
  });

  it('shows a row without a name of its own by the name its links and its suffix give it', () => {
    expect(nameOf(row('', 'TEST place region'))).toBe('TEST place region');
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
