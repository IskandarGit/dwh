import { describe, expect, it } from 'vitest';
import {
  SbpFormat,
  SbpFormatState,
  countOwn,
  dropProp,
  hasOwnColors,
  overFormat,
  ownOrNull,
  paintOf,
  resetTarget,
  sameFormat,
  setProp,
  setScalar,
} from './sbp-report-format';
import { KEY_PLAN, aStandard } from './sbp-reports-testing';

const GRAND = { type: 'part', key: 'grand' } as const;
const PLAN = { type: 'measure', key: KEY_PLAN } as const;

function aState(rep: SbpFormat = {}): SbpFormatState {
  return { id: 'std', base: aStandard(), org: aStandard(), rep };
}

describe('the format of reports', () => {
  it('lays what a report changes over the format of the organization, setting by setting and colour by colour', () => {
    const rep: SbpFormat = {
      size: 16,
      parts: { grand: { fill: '#FFF2CC' } },
      measures: { [KEY_PLAN]: { width: 120 } },
    };

    const format = overFormat(aStandard(), rep);

    expect(format.size).toBe(16);
    expect(format.rowH).toBe(30);
    expect(format.parts?.['grand']).toEqual({ fill: '#FFF2CC', bold: true });
    expect(format.parts?.['group']).toEqual({ fill: '#F3F6FA', bold: true });
    expect(format.measures?.[KEY_PLAN]).toEqual({ width: 120 });
    expect(overFormat(aStandard(), null)).toEqual(aStandard());
  });

  it('keeps a change for one report apart from the format of the organization and counts such changes', () => {
    let state = setProp(aState(), 'rep', GRAND, 'fill', '#FFF2CC');
    state = setProp(state, 'rep', GRAND, 'italic', true);
    state = setScalar(state, 'rep', 'size', 16);

    expect(state.org).toEqual(aStandard());
    expect(state.rep).toEqual({ size: 16, parts: { grand: { fill: '#FFF2CC', italic: true } } });
    expect(countOwn(state.rep)).toBe(3);
    expect(ownOrNull(state.rep)).toEqual(state.rep);
    expect(ownOrNull({})).toBeNull();
    expect(countOwn(null)).toBe(0);
  });

  it('takes what the report said of a thing away when the same thing is set for the organization', () => {
    let state = setProp(aState(), 'rep', GRAND, 'fill', '#FFF2CC');
    state = setScalar(state, 'rep', 'rowH', 40);

    state = setProp(state, 'org', GRAND, 'fill', '#E2F0D9');
    state = setScalar(state, 'org', 'rowH', 26);

    expect(state.org.parts?.['grand'].fill).toBe('#E2F0D9');
    expect(state.org.rowH).toBe(26);
    expect(state.rep).toEqual({});
    expect(overFormat(state.org, state.rep).parts?.['grand'].fill).toBe('#E2F0D9');
  });

  it('leaves the layer a person may not change as it is', () => {
    const onlyOrg = { org: true, rep: false };
    const onlyRep = { org: false, rep: true };
    const own = setProp(aState(), 'rep', GRAND, 'fill', '#FFF2CC');

    expect(setProp(own, 'org', GRAND, 'fill', '#E2F0D9', onlyOrg).rep.parts?.['grand'].fill).toBe('#FFF2CC');
    expect(setScalar(setScalar(own, 'rep', 'size', 16), 'org', 'size', 12, onlyOrg).rep.size).toBe(16);
    expect(dropProp(own, GRAND, 'fill', onlyRep).org.parts?.['grand'].fill).toBe('#DCE6F5');
    expect(dropProp(own, GRAND, 'fill', onlyRep).rep).toEqual({});
    const changed = setProp(own, 'org', GRAND, 'bold', false, onlyOrg);
    expect(resetTarget(changed, GRAND, onlyRep).org.parts?.['grand'].bold).toBe(false);
    expect(resetTarget(changed, GRAND, onlyOrg).rep.parts?.['grand'].fill).toBe('#FFF2CC');
  });

  it('says "no fill" with an empty fill, which stands over the fills of the parts under', () => {
    const state = setProp(aState(), 'org', GRAND, 'fill', '');

    expect(paintOf(state.org, 'parts', 'grand').fill).toBe('');
    expect(sameFormat(state.org, state.base)).toBe(false);
  });

  it('takes a thing of a part away from both layers and brings a part back to the format chosen', () => {
    let state = setProp(aState(), 'org', PLAN, 'width', 140);
    state = setProp(state, 'rep', PLAN, 'dec', 1);
    state = setProp(state, 'org', GRAND, 'fill', '#E2F0D9');
    state = setProp(state, 'rep', GRAND, 'italic', true);

    const dropped = dropProp(dropProp(state, PLAN, 'width'), PLAN, 'dec');
    expect(dropped.org.measures?.[KEY_PLAN]).toEqual({});
    expect(dropped.rep.measures).toBeUndefined();

    const back = resetTarget(state, GRAND);
    expect(back.org.parts?.['grand']).toEqual({ fill: '#DCE6F5', bold: true });
    expect(back.rep.parts).toBeUndefined();
    const gone = resetTarget(state, PLAN);
    expect(gone.org.measures?.[KEY_PLAN]).toBeUndefined();
    expect(gone.rep.measures).toBeUndefined();
  });

  it('tells two formats apart by what they say, not by how they are written', () => {
    const written: SbpFormat = { ...aStandard(), measures: { [KEY_PLAN]: {} }, rows: undefined, wrapLabels: false };

    expect(sameFormat(aStandard(), written)).toBe(true);
    expect(sameFormat(aStandard(), { ...aStandard(), rowH: 31 })).toBe(false);
    expect(sameFormat(aStandard(), { ...aStandard(), measures: { [KEY_PLAN]: { dec: 1 } } })).toBe(false);
  });

  it('finds a colour of its own: one the standard format does not have in the same place', () => {
    const standard = aStandard();

    expect(hasOwnColors(standard, standard)).toBe(false);
    expect(hasOwnColors({ ...standard, size: 16, grid: 'full', rowH: 40 }, standard)).toBe(false);
    expect(hasOwnColors(setProp(aState(), 'org', PLAN, 'width', 140).org, standard)).toBe(false);
    expect(hasOwnColors(setProp(aState(), 'org', GRAND, 'bold', false).org, standard)).toBe(false);
    expect(hasOwnColors(setProp(aState(), 'org', GRAND, 'fill', '#FFF2CC').org, standard)).toBe(true);
    expect(hasOwnColors(setProp(aState(), 'org', GRAND, 'fill', '').org, standard)).toBe(true);
    expect(hasOwnColors(setProp(aState(), 'org', PLAN, 'color', '#C00000').org, standard)).toBe(true);
    expect(hasOwnColors({ ...standard, gridColor: '#000000' }, standard)).toBe(true);
    expect(hasOwnColors(dropProp(aState(), { type: 'part', key: 'miss' }, 'color').org, standard)).toBe(true);
  });
});
