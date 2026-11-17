import { describe, expect, it } from 'vitest';
import { SbpFormat } from './sbp-report-format';
import { SbpLook, buildLook } from './sbp-report-look';
import {
  cellPaint,
  cellTargets,
  headTargets,
  labelPaint,
  labelTargets,
  lineTargets,
  marksOf,
  paintLook,
} from './sbp-report-paint';
import { KEY_FACT, KEY_PLAN, SEP, aSheetFormat, aSpec, aStandard, aTable } from './sbp-reports-testing';

const look = (format: SbpFormat | null = null): SbpLook => buildLook(aTable(), aSpec(), 'ru', 'Total', format);

/** Banks with their branches by programs and months, with subtotals of both: every kind of row and of column. */
function grouped(): SbpLook {
  const cell = (n: number) => [n];
  const table = aTable({
    rowHeads: ['Bank', 'Branch'],
    values: ['Fact'],
    shortValues: ['Fact'],
    valueKeys: [KEY_FACT],
    kinds: ['num'],
    cols: [
      { key: 'P1' + SEP + '2026-01', label: 'P1 · January', labels: ['P1', 'January'], sub: false },
      { key: 'P1' + SEP + '__sub', label: 'Total: P1', labels: ['P1'], sub: true },
      { key: '__total', label: 'Total', labels: [], sub: false },
    ],
    lines: [
      { key: '__total', kind: 'total', labels: ['Total', ''], miss: false, cells: [cell(9), cell(9), cell(9)] },
      {
        key: 'A' + SEP + '1',
        kind: 'row',
        labels: ['Bank A', 'Branch 1'],
        miss: false,
        cells: [cell(4), cell(4), cell(4)],
      },
      {
        key: 'A' + SEP + '__sub',
        kind: 'sub',
        labels: ['Total: Bank A', ''],
        miss: false,
        cells: [cell(4), cell(4), cell(4)],
      },
      {
        key: '__unset' + SEP + '__unset',
        kind: 'row',
        labels: ['(not set)', '(not set)'],
        miss: true,
        cells: [cell(5), cell(5), cell(0)],
      },
      {
        key: '__unset' + SEP + '__sub',
        kind: 'sub',
        labels: ['Total: (not set)', ''],
        miss: false,
        cells: [cell(5), cell(5), cell(-1)],
      },
    ],
  });
  const spec = aSpec({
    rows: [
      { t: 'level', dim: '1' },
      { t: 'level', dim: '2' },
    ],
    cols: [{ t: 'level', dim: '3' }, { t: 'period' }],
    values: [{ t: 'measure', name: 'Fact', agg: 'sum', div: 1 }],
  });
  return buildLook(table, spec, 'ru', 'Total');
}

describe('a report painted by a format', () => {
  it('paints a number by the rules in one order: the kind of row, the value, its column, the row over them', () => {
    const view = grouped();
    const [grand, group, nested, missGroup] = view.rows;
    const format: SbpFormat = {
      ...aStandard(),
      parts: {
        ...aStandard().parts,
        nested: { fill: '#111111', color: '#111111' },
        subcol: { fill: '#555555' },
        totalcol: { fill: '#666666' },
      },
      kinds: { num: { fill: '#222222', color: '#222222' } },
      measures: { [KEY_FACT]: { fill: '#333333' } },
      groups: { P1: { fill: '#444444' } },
    };

    // A nested row: its kind, then the kind of the value, the value, the group of the column, the subtotal column.
    expect(cellPaint(format, view, nested, 0, 0)).toEqual({ fill: '#444444', color: '#222222' });
    expect(cellPaint(format, view, nested, 1, 0).fill).toBe('#555555');
    expect(cellPaint(format, view, nested, 2, 0).fill).toBe('#666666');
    // The row of a subtotal and of the total stands over the columns; the row of what is not set over them.
    expect(cellPaint(format, view, group, 1, 0)).toEqual({ fill: '#F3F6FA', color: '#222222', bold: true });
    expect(cellPaint(format, view, grand, 2, 0).fill).toBe('#DCE6F5');
    expect(cellPaint(format, view, missGroup, 0, 0)).toEqual({
      fill: '#F3F6FA',
      color: '#8A5A00',
      bold: true,
      italic: true,
    });
    // The row itself stands over everything.
    const own = { ...format, rows: { A: { fill: '#777777', bold: false } } };
    expect(cellPaint(own, view, group, 1, 0)).toEqual({ fill: '#777777', color: '#222222', bold: false });
    expect(cellPaint(own, view, missGroup, 0, 0).fill).toBe('#F3F6FA');
  });

  it('paints the labels of a row by the columns of labels, the kind of the row and the row itself', () => {
    const view = grouped();
    const format: SbpFormat = {
      ...aStandard(),
      parts: { ...aStandard().parts, label: { color: '#1F4E79', italic: true } },
      rows: { ['A' + SEP + '1']: { bold: true } },
    };

    expect(labelPaint(format, view.rows[0])).toEqual({ fill: '#DCE6F5', color: '#1F4E79', bold: true, italic: true });
    expect(labelPaint(format, view.rows[2])).toEqual({ color: '#1F4E79', bold: true, italic: true });
    expect(labelPaint(format, view.rows[3]).color).toBe('#8A5A00');
  });

  it('draws the standard format by the classes of the screen alone: nothing is set on a cell', () => {
    const painted = paintLook(look(), aStandard(), aStandard());

    expect(painted.mode).toBe('plain');
    expect(painted.table).toBeNull();
    expect(painted.title).toBeNull();
    expect(painted.classes).toBe('');
    expect(painted.cells).toEqual([]);
    expect(paintLook(look(), null, aStandard()).mode).toBe('plain');
    expect(paintLook(look(), aStandard(), null).mode).toBe('plain');
  });

  it('keeps the colours of the theme while the format has no colour of its own', () => {
    const format = { ...aStandard(), size: 16, rowH: 40, grid: 'full', upper: true, wrap: false, wrapLabels: true };

    const painted = paintLook(look(format), format, aStandard());

    expect(painted.mode).toBe('themed');
    expect(painted.classes).toBe(
      ' sbp-rpt-table--own sbp-rpt-table--full sbp-rpt-table--upper sbp-rpt-table--nowrap sbp-rpt-table--wrap-labels',
    );
    expect(painted.table).toContain('--sbp-f-size:16px;--sbp-f-row:40px;');
    expect(painted.table).toContain('--sbp-f-grid:var(--border-subtle);--sbp-f-sep:var(--border-color);');
    expect(painted.head[0][0]).toBe(
      'background-color:var(--bg-hover);color:var(--text-main);font-weight:600;font-style:normal;',
    );
    expect(painted.labels[0]).toBe(
      'background-color:var(--primary-subtle);color:var(--text-main);font-weight:600;font-style:normal;',
    );
    // The first row has a zero in its fact: a zero is paler; the row of what is not set is italic.
    expect(painted.cells[1][1]).toContain('color:var(--text-light);');
    expect(painted.cells[2][0]).toBe(
      'background-color:var(--bg-surface);color:var(--warning-text);font-weight:400;font-style:italic;',
    );
    expect(painted.cells[1][3]).toContain('background-color:var(--bg-app);');
    // Letters of 16 for 13: the line under the name grows as much, the name keeps the size of the screen.
    expect(painted.title).toBe('color:var(--text-main);font-weight:700;font-style:normal;');
    expect(painted.sub).toBe('font-size:1rem;color:var(--text-muted);font-weight:400;font-style:normal;');
  });

  it('leaves the name of the report and the line under it in the sizes of the screen while the format asks for no other', () => {
    const format = { ...aStandard(), repeat: true };

    const painted = paintLook(look(format), format, aStandard());

    expect(painted.mode).toBe('themed');
    expect(painted.title).toBe('color:var(--text-main);font-weight:700;font-style:normal;');
    expect(painted.sub).toBe('color:var(--text-muted);font-weight:400;font-style:normal;');
    expect(paintLook(look(), { ...format, titleSize: 22 }, aStandard()).title).toContain('font-size:1.3026rem;');
  });

  it('draws a format with a colour of its own as a sheet: on white, in the exact colours', () => {
    const format = aSheetFormat();

    const painted = paintLook(look(format), format, aStandard());

    expect(painted.mode).toBe('sheet');
    expect(painted.table).toContain("font-family:Calibri, Carlito, 'Segoe UI', sans-serif;");
    expect(painted.table).toContain('--sbp-f-align:center;');
    expect(painted.table).toContain('--sbp-f-grid:#E3E7ED;');
    expect(painted.head[0][0]).toBe('background-color:#FFFFFF;color:#C00000;font-weight:600;font-style:normal;');
    expect(painted.labels[0]).toBe('background-color:#DAE3F3;color:#1F2A37;font-weight:600;font-style:normal;');
    expect(painted.cells[2][0]).toBe('background-color:#FFFFFF;color:#8A5A00;font-weight:400;font-style:italic;');
    expect(painted.title).toContain('color:#111827;font-weight:700;');
    expect(painted.title).not.toContain('font-size');
    expect(painted.sub).toContain('font-size:0.9375rem;');
    expect(painted.showSub).toBe(true);
    expect(paintLook(look(), { ...format, showSub: false, stickyTotal: false }, aStandard())).toMatchObject({
      showSub: false,
      stickyTotal: false,
    });
  });

  it('gives a number below zero the colour of its own whatever its part says', () => {
    const table = aTable();
    table.lines[1].cells[0][0] = -5;
    const format = { ...aStandard(), negColor: '#FF0000', kinds: { num: { color: '#1F4E79' } } };

    const painted = paintLook(buildLook(table, aSpec(), 'ru', 'Total', format), format, aStandard());

    expect(painted.cells[1][0]).toContain('color:#FF0000;');
    expect(painted.cells[2][0]).toContain('color:#8A5A00;');
    expect(painted.cells[0][0]).toContain('color:#1F4E79;');
  });

  it('tells what a click on the head picks: the head, the column of labels, a value, its kind, its columns', () => {
    const view = grouped();
    const keys = (targets: { type: string; key: string }[]) => targets.map((target) => target.type + ':' + target.key);

    expect(keys(headTargets(view, view.head[0][0], 0))).toEqual(['part:head', 'part:label', 'labelcol:0']);
    expect(keys(headTargets(view, view.head[0][1], 0))).toEqual(['part:head', 'group:P1']);
    expect(keys(headTargets(view, view.head[0][2], 0))).toEqual(['part:head', 'part:totalcol']);
    expect(keys(headTargets(view, view.head[1][0], 1))).toEqual(['part:head', 'group:2026-01']);
    expect(keys(headTargets(view, view.head[1][1], 1))).toEqual(['part:head', 'part:subcol', 'group:P1']);
    expect(keys(headTargets(view, view.head[2][0], 2))).toEqual([
      'part:head2',
      'measure:' + KEY_FACT,
      'kind:num',
      'group:2026-01',
      'group:P1',
    ]);
    expect(headTargets(view, view.head[1][0], 1)[1].label).toEqual({
      key: 'sbp.reports.format.target.columns',
      args: { name: 'January' },
    });
    expect(keys(lineTargets('title'))).toEqual(['part:title']);
  });

  it('tells what a click on a row picks: the kind of the row, the row itself, and for a number its value', () => {
    const view = grouped();
    const [grand, group, nested, missGroup] = view.rows;
    const keys = (targets: { type: string; key: string }[]) => targets.map((target) => target.type + ':' + target.key);

    expect(keys(labelTargets(view, grand, 0))).toEqual(['part:grand', 'part:label', 'labelcol:0']);
    expect(keys(labelTargets(view, group, 0))).toEqual(['part:group', 'row:A', 'part:label', 'labelcol:0']);
    expect(keys(labelTargets(view, missGroup, 0))).toEqual([
      'part:group',
      'part:miss',
      'row:__unset',
      'part:label',
      'labelcol:0',
    ]);
    expect(keys(cellTargets(view, nested, 1))).toEqual([
      'measure:' + KEY_FACT,
      'kind:num',
      'part:subcol',
      'group:P1',
      'part:nested',
      'row:A' + SEP + '1',
    ]);
    expect(labelTargets(view, group, 0)[0].label).toEqual({
      key: 'sbp.reports.format.target.group',
      args: { name: 'Bank' },
    });
    expect(labelTargets(view, nested, 0)[1].label.args).toEqual({ name: 'Bank A · Branch 1' });
    expect(keys(labelTargets(look(), look().rows[1], 0))).toEqual(['part:row', 'row:01', 'part:label', 'labelcol:0']);
  });

  it('finds the picked part on the screen: a row, a column, a cell of the head', () => {
    const view = grouped();
    const mark = (type: string, key: string) =>
      marksOf(view, { type, key, label: { key: '' } } as Parameters<typeof marksOf>[1]);

    expect(mark('part', 'grand').rows).toEqual([true, false, false, false, false]);
    expect(mark('part', 'miss').rows).toEqual([false, false, false, true, true]);
    expect(mark('row', 'A').rows).toEqual([false, true, false, false, false]);
    expect(mark('part', 'subcol').columns).toEqual([false, true, false]);
    expect(mark('part', 'totalcol').columns).toEqual([false, false, true]);
    expect(mark('group', 'P1').columns).toEqual([true, true, false]);
    // The cells of the head under the picked group are outlined with it.
    expect(mark('group', 'P1').head).toEqual([
      ['', 'col', ''],
      ['col', 'col'],
      ['col', 'col', ''],
    ]);
    expect(mark('measure', KEY_FACT).columns).toEqual([true, true, true]);
    expect(mark('kind', 'cnt').columns).toEqual([false, false, false]);
    expect(mark('part', 'head').head).toEqual([
      ['box', 'box', 'box'],
      ['box', 'box'],
      ['', '', ''],
    ]);
    expect(mark('part', 'head2').head[2]).toEqual(['box', 'box', 'box']);
    expect(mark('part', 'label').labels).toEqual([true]);
    expect(mark('labelcol', '0').head[0][0]).toBe('col');
    expect(mark('part', 'title').title).toBe(true);
    expect(marksOf(view, null).rows).toEqual([]);
    expect(marksOf(look(), { type: 'measure', key: KEY_PLAN, label: { key: '' } }).columns).toEqual([
      true,
      false,
      false,
      true,
      false,
      false,
    ]);
  });
});
