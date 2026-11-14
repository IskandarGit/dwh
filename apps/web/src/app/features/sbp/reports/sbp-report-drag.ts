import { Injectable } from '@angular/core';
import { SbpDragged } from './sbp-report-state';

/**
 * What a person drags over the screen of reports at the moment: a field of the list or a chip of a shelf. The
 * browser carries only text with a drag, so the thing itself is kept here from the start of the drag to the drop.
 */
@Injectable()
export class SbpReportDrag {
  private dragged: SbpDragged | null = null;

  /** Starts a drag: remembers what is dragged and marks the drag as a move of ours. */
  start(event: DragEvent, dragged: SbpDragged): void {
    this.dragged = dragged;
    if (event.dataTransfer) {
      event.dataTransfer.setData('text/plain', 'sbp-report');
      event.dataTransfer.effectAllowed = 'move';
    }
  }

  /** What is dragged; null — nothing of this screen. */
  current(): SbpDragged | null {
    return this.dragged;
  }

  /** The drag is over, dropped or not. */
  end(): void {
    this.dragged = null;
  }
}
