import { describe, expect, it } from 'vitest';
import { SbpLinksView } from '../sbp-loads.api';
import {
  bookAt,
  draftsChanged,
  draftsOf,
  draftsReady,
  editsOf,
  leadsOn,
  marked,
  nameAt,
  nameMissing,
  withMark,
  withName,
} from './sbp-links';

const view: SbpLinksView = {
  loadId: 7,
  revision: 3,
  fileName: 'TEST.xlsx',
  sheet: 'TEST',
  forms: 1,
  columns: [
    { letters: 'C', name: 'Office', bookId: 1, field: 'Office', links: [{ hops: ['11', '21'], name: 'Region' }] },
    { letters: 'N', name: 'District', bookId: 2, field: 'District of the borrower', links: [] },
  ],
  texts: [],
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
  fields: [],
};

describe('the links of a file to the reference books', () => {
  it('marks every step of a kept link: a step that only leads on has no name', () => {
    const [office, district] = draftsOf(view);

    expect(marked(office, ['11'])).toBe(true);
    expect(nameAt(office, ['11'])).toBe('');
    expect(leadsOn(office, ['11'])).toBe(true);
    expect(nameAt(office, ['11', '21'])).toBe('Region');
    expect(marked(office, ['12'])).toBe(false);
    expect(district.marks).toEqual({});
  });

  it('asks a name only of the last marked step of a way', () => {
    const [office] = draftsOf(view);
    const self = withMark(office, ['12'], true);

    expect(nameMissing(office, ['11'])).toBe(false);
    expect(nameMissing(self, ['12'])).toBe(true);
    expect(draftsReady([self])).toBe(false);
    expect(draftsReady([withName(self, ['12'], 'Head office of the bank')])).toBe(true);
  });

  it('takes a mark away together with every step after it', () => {
    const [office] = draftsOf(view);
    const bare = withMark(office, ['11'], false);

    expect(bare.marks).toEqual({});
    expect(withName(bare, ['11'], 'District of the office')).toBe(bare);
  });

  it('sends the name of the field of every column and its named ways only', () => {
    const [office, district] = draftsOf(view);
    const named = withName(office, ['11'], ' District of the office ');

    expect(editsOf([named, district])).toEqual([
      {
        letters: 'C',
        field: 'Office',
        links: [
          { hops: ['11'], name: 'District of the office' },
          { hops: ['11', '21'], name: 'Region' },
        ],
      },
      { letters: 'N', field: 'District of the borrower', links: [] },
    ]);
  });

  it('tells whether a person changed anything since the links were read', () => {
    const drafts = draftsOf(view);

    expect(draftsChanged(view, drafts)).toBe(false);
    expect(draftsChanged(view, [{ ...drafts[0], field: 'Branch' }, drafts[1]])).toBe(true);
    expect(draftsChanged(view, [withMark(drafts[0], ['12'], true), drafts[1]])).toBe(true);
    expect(draftsChanged(view, [withName(withMark(drafts[0], ['12'], true), ['12'], 'Head office'), drafts[1]])).toBe(
      true,
    );
  });

  it('finds the book a way ends at, also through a link of a book to itself', () => {
    expect(bookAt(view.books, 1, [])?.name).toBe('Office');
    expect(bookAt(view.books, 1, ['11', '21'])?.name).toBe('Region');
    expect(bookAt(view.books, 1, ['12', '12', '11'])?.name).toBe('District');
    expect(bookAt(view.books, 1, ['21'])).toBeNull();
  });
});
