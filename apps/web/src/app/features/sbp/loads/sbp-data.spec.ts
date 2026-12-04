import { describe, expect, it } from 'vitest';
import { SbpLoadCounts, SbpLoadItem } from '../sbp-loads.api';
import {
  candidateRows,
  columnRole,
  dataBadges,
  dataTiles,
  keyText,
  originOfQuery,
  originQuery,
  periodText,
  rowLabel,
  whenLoaded,
  whereText,
} from './sbp-data';

function counts(read: number, loaded: number, rejected: number, extra: Partial<SbpLoadCounts> = {}): SbpLoadCounts {
  return { read, loaded, rejected, totalState: 'none', totalCols: 0, totalBad: 0, ...extra };
}

function item(id: number, extra: Partial<SbpLoadItem> = {}): SbpLoadItem {
  return {
    id,
    status: 'loaded',
    fileName: `TEST ${id}.xlsx`,
    sheet: 'TEST',
    modifiedAt: '2026-11-13T10:00:00Z',
    ...extra,
  };
}

describe('sbp data list', () => {
  it('sums the counts of the loads into the tiles and finds the last load', () => {
    const tiles = dataTiles([
      item(1, { counts: counts(10, 8, 2), loadedAt: '2026-11-10T10:00:00Z' }),
      item(2, { counts: counts(5, 5, 0), loadedAt: '2026-11-12T10:00:00Z' }),
      item(3, { counts: counts(7, 6, 1), loadedAt: '2026-11-11T10:00:00Z' }),
    ]);

    expect(tiles.files).toBe(3);
    expect(tiles.read).toBe(22);
    expect(tiles.loaded).toBe(19);
    expect(tiles.rejected).toBe(3);
    expect(tiles.withRemarks).toBe(2);
    expect(tiles.last?.id).toBe(2);
  });

  it('counts a load without counts as a file and sums nothing for it', () => {
    const tiles = dataTiles([item(1), item(2, { counts: null })]);

    expect(tiles.files).toBe(2);
    expect(tiles.read).toBe(0);
    expect(tiles.withRemarks).toBe(0);
    expect(tiles.last?.id).toBe(1);
    expect(dataTiles([]).last).toBeNull();
  });

  it('takes the last change for the time of loading when the server names no other', () => {
    expect(whenLoaded(item(1))).toBe('2026-11-13T10:00:00Z');
    expect(whenLoaded(item(1, { loadedAt: '2026-11-01T10:00:00Z' }))).toBe('2026-11-01T10:00:00Z');
  });

  it('marks the rows that are not loaded and how the sums stand against the total of the file', () => {
    expect(dataBadges(item(1))).toEqual([]);
    expect(dataBadges(item(1, { counts: counts(3, 3, 0) }))).toEqual([
      { key: 'sbp.data.badge.total_none', tone: 'plain' },
    ]);
    expect(dataBadges(item(1, { counts: counts(3, 3, 0, { totalState: 'empty' }) }))).toEqual([
      { key: 'sbp.data.badge.total_empty', tone: 'plain' },
    ]);
    expect(dataBadges(item(1, { counts: counts(3, 2, 1, { totalState: 'ok', totalCols: 2 }) }))).toEqual([
      { key: 'sbp.data.badge.rejected', args: { n: 1 }, tone: 'warn' },
      { key: 'sbp.data.badge.total_ok', tone: 'ok' },
    ]);
    expect(dataBadges(item(1, { counts: counts(3, 3, 0, { totalState: 'bad', totalCols: 4, totalBad: 1 }) }))).toEqual([
      { key: 'sbp.data.badge.total_bad', args: { bad: 1, total: 4 }, tone: 'err' },
    ]);
  });

  it('says where the period comes from', () => {
    expect(periodText(null, null)).toBeNull();
    expect(periodText('header', null)).toEqual({ key: 'sbp.check.period.header' });
    expect(periodText('load', null)).toEqual({ key: 'sbp.check.period.load' });
    expect(periodText('E', 'TEST сана')).toEqual({
      key: 'sbp.check.period.column',
      args: { letters: 'E', name: 'TEST сана' },
    });
  });

  it('names a row of a book by its code and name, and by the code alone when it has no name of its own', () => {
    expect(rowLabel('26', 'TEST шаҳар')).toBe('26 · TEST шаҳар');
    expect(rowLabel('26', '')).toBe('26');
    expect(rowLabel('26', '26')).toBe('26');
    expect(keyText({ bookId: 1, bookName: 'TEST книга', code: '26', name: 'TEST шаҳар' })).toEqual({
      key: 'sbp.data.key',
      args: { book: 'TEST книга', row: '26 · TEST шаҳар' },
    });
    expect(
      candidateRows([
        { bookId: 1, code: 'A', name: 'TEST а', where: ['file'] },
        { bookId: 1, code: 'B', name: '', where: ['sheet'] },
      ]),
    ).toBe('A · TEST а; B');
  });

  it('names the place a key was found in', () => {
    expect(whereText('file')).toEqual({ key: 'sbp.card.where.file' });
    expect(whereText('floor')).toEqual({ key: 'sbp.card.where.floor' });
    expect(whereText('above:B2')).toEqual({ key: 'sbp.card.where.above', args: { cell: 'B2' } });
  });

  it('names the role of a loaded column', () => {
    expect(columnRole({ letters: 'A', name: 'TEST', role: 'num' })).toEqual({ key: 'sbp.cols.role.num' });
    expect(columnRole({ letters: 'A', name: 'TEST', role: 'ref:1', bookName: 'TEST книга' })).toEqual({
      key: 'sbp.cols.role.book',
      args: { name: 'TEST книга' },
    });
    expect(
      columnRole({ letters: 'A', name: 'TEST', role: 'ref:1:7', bookName: 'TEST книга', roleName: 'TEST роль' }),
    ).toEqual({ key: 'sbp.card.role_of_book', args: { book: 'TEST книга', role: 'TEST роль' } });
    expect(columnRole({ letters: 'A', name: 'TEST', role: 'ref:9' })).toEqual({ key: 'sbp.cols.role.text' });
  });

  it('reads the load a file is brought for from the address, and writes it back', () => {
    expect(originOfQuery(null, null)).toBeNull();
    expect(originOfQuery('12', null)).toEqual({ id: 12, kind: 'replace' });
    expect(originOfQuery(null, '7')).toEqual({ id: 7, kind: 'period' });
    expect(originOfQuery('12', '7')).toEqual({ id: 12, kind: 'replace' });
    expect(originOfQuery('abc', '0')).toBeNull();
    expect(originOfQuery('-1', '1.5')).toBeNull();
    expect(originQuery('replace', 12)).toEqual({ replace: 12 });
    expect(originQuery('period', 7)).toEqual({ period: 7 });
  });
});
