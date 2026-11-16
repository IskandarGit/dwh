import { Injectable, signal } from '@angular/core';
import { SbpDragged } from './sbp-report-state';
import { SbpShelf } from './sbp-reports.api';

/**
 * What a person drags over the screen of reports at the moment: a field of the list or a chip of a shelf. The
 * browser carries only text with a drag, so the thing itself is kept here from the start of the drag to the drop.
 * While it is kept, the shelves that would take it show themselves as places to drop.
 */
@Injectable()
export class SbpReportDrag {
  private readonly dragged = signal<SbpDragged | null>(null);

  /** Starts a drag: remembers what is dragged and marks the drag as a move of ours. */
  start(event: DragEvent, dragged: SbpDragged): void {
    this.dragged.set(dragged);
    if (event.dataTransfer) {
      event.dataTransfer.setData('text/plain', 'sbp-report');
      event.dataTransfer.effectAllowed = 'move';
    }
  }

  /** What is dragged; null — nothing of this screen. */
  current(): SbpDragged | null {
    return this.dragged();
  }

  /**
   * Whether the shelf would take what is dragged now. A measure lies only among the values and the period never
   * does; a chip of the values stays among them, and a chip of another shelf does not come to them.
   */
  fits(shelf: SbpShelf): boolean {
    const dragged = this.dragged();
    if (!dragged) return false;
    if ('field' in dragged) {
      if (dragged.field.t === 'measure') return shelf === 'values';
      return dragged.field.t === 'period' ? shelf !== 'values' : true;
    }
    return (dragged.shelf === 'values') === (shelf === 'values');
  }

  /** The drag is over, dropped or not. */
  end(): void {
    this.dragged.set(null);
  }
}
