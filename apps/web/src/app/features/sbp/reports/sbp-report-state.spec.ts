import { describe, expect, it } from 'vitest';
import {
  SbpDraft,
  addRatio,
  bookOf,
  canBuild,
  dropOnShelf,
  moveItem,
  plainValues,
  removeItem,
  reorderItems,
  setCodes,
  setLabels,
  setPath,
  setRange,
  setRole,
  toggleField,
} from './sbp-report-state';
import { emptySpec } from './sbp-reports.api';
import { aField, aSpec } from './sbp-reports-testing';

const district = aField({ dim: '5', name: 'District' });
const bank = aField({ dim: '2', name: 'Bank' });
const period = aField({ t: 'period', dim: null, name: 'Period' });
const plan = aField({ t: 'measure', dim: null, name: 'Plan' });
const contract = aField({ t: 'measure', dim: null, name: 'Contract', id: true });

describe('the shelves of a report', () => {
  it('puts a field on a shelf and takes it off when it is pressed again', () => {
    const one = toggleField(emptySpec(), district, 'rows')!;
    expect(one.rows).toEqual([{ t: 'level', dim: '5' }]);
    expect(toggleField(one, district, 'rows')!.rows).toEqual([]);
  });

  it('keeps a field on rows or on columns, never on both', () => {
    const onRows = toggleField(emptySpec(), district, 'rows')!;
    const moved = toggleField(onRows, district, 'cols')!;
    expect(moved.rows).toEqual([]);
    expect(moved.cols).toEqual([{ t: 'level', dim: '5' }]);
  });

  it('counts a measure by sum and a number of a document by its different values', () => {
    const spec = toggleField(toggleField(emptySpec(), plan, 'values')!, contract, 'values')!;
    expect(spec.values).toEqual([
      { t: 'measure', name: 'Plan', agg: 'sum', div: 1 },
      { t: 'measure', name: 'Contract', agg: 'uniq', div: 1 },
    ]);
  });

  it('does not take a measure on rows, columns or filters, nor the period among the values', () => {
    expect(toggleField(emptySpec(), plan, 'rows')).toBeNull();
    expect(toggleField(emptySpec(), plan, 'filters')).toBeNull();
    expect(toggleField(emptySpec(), period, 'values')).toBeNull();
  });

  it('starts a filter with nothing chosen: all the values stay', () => {
    const spec = toggleField(toggleField(emptySpec(), district, 'filters')!, period, 'filters')!;
    expect(spec.filters).toEqual([
      { t: 'level', dim: '5', codes: [] },
      { t: 'period', from: '', to: '' },
    ]);
  });

  it('makes the ratio of the second value to the first, in percent, of two values that are not ratios', () => {
    expect(addRatio(toggleField(emptySpec(), plan, 'values')!)).toBeNull();
    const spec = addRatio(aSpec({ values: aSpec().values.slice(0, 2) }))!;
    expect(spec.values[2]).toEqual({ t: 'ratio', a: 1, b: 0, pct: true });
    expect(plainValues(spec)).toBe(2);
  });

  it('drops a ratio with the value it was counted from and keeps the other ratios pointing at the same values', () => {
    const spec = aSpec({
      values: [
        { t: 'measure', name: 'Old', agg: 'sum', div: 1 },
        { t: 'measure', name: 'Plan', agg: 'sum', div: 1 },
        { t: 'measure', name: 'Fact', agg: 'sum', div: 1 },
        { t: 'ratio', a: 2, b: 1, pct: true },
        { t: 'ratio', a: 0, b: 1, pct: false },
      ],
    });
    const left = removeItem(spec, 'values', 0)!;
    expect(left.values.map((value) => value.t)).toEqual(['measure', 'measure', 'ratio']);
    expect(left.values[2]).toEqual({ t: 'ratio', a: 1, b: 0, pct: true });
  });

  it('moves a chip, tells the places of the parts of a ratio again and keeps the open setting with its chip', () => {
    const draft: SbpDraft = { spec: aSpec(), selected: { shelf: 'values', i: 2 } };
    const moved = moveItem(draft, 'values', 0, 1)!;
    expect(moved.spec.values.map((value) => value.name ?? 'ratio')).toEqual(['Fact', 'Plan', 'ratio']);
    expect(moved.spec.values[2]).toEqual({ t: 'ratio', a: 0, b: 1, pct: true });
    expect(moved.selected).toEqual({ shelf: 'values', i: 2 });
    expect(moveItem(draft, 'values', 1, 1)).toBeNull();
  });

  it('lays the chips out in the order the sortable list gives', () => {
    const draft: SbpDraft = { spec: aSpec(), selected: { shelf: 'values', i: 0 } };
    const next = reorderItems(draft, 'values', [2, 0, 1])!;
    expect(next.spec.values[0]).toEqual({ t: 'ratio', a: 2, b: 1, pct: true });
    expect(next.selected).toEqual({ shelf: 'values', i: 1 });
    expect(reorderItems(draft, 'values', [0, 1, 2])).toBeNull();
    expect(reorderItems(draft, 'values', [0, 0, 1])).toBeNull();
  });

  it('drops a dragged field on a shelf, a chip at a place of its own shelf, and a chip over to another shelf', () => {
    const start: SbpDraft = {
      spec: aSpec({
        rows: [
          { t: 'level', dim: '5' },
          { t: 'level', dim: '2' },
        ],
      }),
      selected: null,
    };
    const withField = dropOnShelf(start, 'filters', { field: bank })!;
    expect(withField.spec.filters).toEqual([{ t: 'level', dim: '2', codes: [] }]);

    const swapped = dropOnShelf(start, 'rows', { shelf: 'rows', i: 1 }, 0)!;
    expect(swapped.spec.rows.map((row) => row.dim)).toEqual(['2', '5']);

    const over = dropOnShelf(start, 'cols', { shelf: 'rows', i: 0 }, 0)!;
    expect(over.spec.rows.map((row) => row.dim)).toEqual(['2']);
    expect(over.spec.cols).toEqual([{ t: 'level', dim: '5' }, { t: 'period' }]);

    expect(dropOnShelf(start, 'rows', { shelf: 'values', i: 0 })).toBeNull();
    expect(dropOnShelf(start, 'values', { shelf: 'rows', i: 0 })).toBeNull();
  });

  it('takes a cut in another role and carries how it is signed over to that role', () => {
    const signed = setLabels(aSpec(), '5', ['code', 'name']);
    const other = setRole(signed, 'rows', 0, '5:9');
    expect(other.rows[0]).toEqual({ t: 'level', dim: '5:9' });
    expect(other.levels['5:9']).toEqual({ labels: ['code', 'name'] });
    expect(bookOf('5:9')).toBe('5');
  });

  it('signs a cut with the name when nothing is chosen, keeps the codes and the months of a filter', () => {
    expect(setLabels(aSpec(), '5', []).levels['5'].labels).toEqual(['name']);
    const filtered = aSpec({
      filters: [
        { t: 'level', dim: '5', codes: [] },
        { t: 'period', from: '', to: '' },
      ],
    });
    expect(setCodes(filtered, 0, ['01', '02']).filters[0].codes).toEqual(['01', '02']);
    expect(setRange(filtered, 1, ' 2026-01 ', '2026-06').filters[1]).toEqual({
      t: 'period',
      from: '2026-01',
      to: '2026-06',
    });
    expect(setPath(aSpec(), '5', 7, 'C>12').levels['5'].paths).toEqual({ '7': 'C>12' });
  });

  it('counts a report only with a value and a field on rows or columns', () => {
    expect(canBuild(emptySpec())).toBe(false);
    expect(canBuild(aSpec({ rows: [], cols: [] }))).toBe(false);
    expect(canBuild(aSpec())).toBe(true);
  });
});
