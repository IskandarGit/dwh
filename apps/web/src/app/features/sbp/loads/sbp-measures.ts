import { SbpMeasureLine, SbpMeasureOption } from '../sbp-loads.api';

/** The choice "as the header names it" in the list of measures of a line. */
export const SBP_MEASURE_AS_HEADER = '__header';

/** What two spellings of one measure share: the case and the spaces do not tell measures apart. */
export function measureKey(name: string): string {
  return name.toLowerCase().replace(/\s+/g, ' ').trim();
}

/** The measures of the files a line may count in: of its kind, and other than the one its header names. */
export function measureChoices(line: SbpMeasureLine, options: SbpMeasureOption[]): string[] {
  const own = measureKey(line.header);
  return options
    .filter((option) => option.id === line.id && measureKey(option.name) !== own)
    .map((option) => option.name);
}

/** What the list of a line shows as chosen: a measure of the files, else "as the header names it". */
export function measureChoice(line: SbpMeasureLine, options: SbpMeasureOption[]): string {
  const now = measureKey(line.name);
  return measureChoices(line, options).find((name) => measureKey(name) === now) ?? SBP_MEASURE_AS_HEADER;
}

/**
 * Whether the measures are worth a place on the screen: a line may count in a measure of another name, or stands
 * apart from the measures of the other files. A sheet whose measures have nothing to be mixed up with shows none.
 */
export function measuresMatter(lines: SbpMeasureLine[], options: SbpMeasureOption[]): boolean {
  return lines.some((line) => line.alone || line.name !== line.header || measureChoices(line, options).length > 0);
}

/** The measures of a sheet and what each of them may count in. */
export interface SbpMeasures {
  lines: SbpMeasureLine[];
  options: SbpMeasureOption[];
}

/** The measures an answer of the server carries: the columns of a load being set up, or the card of a loaded one. */
export function measuresOf(answer: { measures: SbpMeasureLine[]; measureOptions: SbpMeasureOption[] }): SbpMeasures {
  return { lines: answer.measures, options: answer.measureOptions };
}
