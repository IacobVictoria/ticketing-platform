import { httpResource } from '@angular/common/http';
import { Component, input } from '@angular/core';
import { EventSeat, EventSector } from '../events/event.model';

/**
 * Booking only knows seat and sector ids; their names come from platform.
 * While loading (or if platform does not answer) a neutral text is shown instead.
 */
@Component({
  selector: 'app-seat-label',
  template: `
    @if (seat.value(); as s) {
      {{ s.sectorName }}, rândul {{ s.rowLabel }}, locul {{ s.seatNumber }}
    } @else {
      Loc
    }
  `,
})
export class SeatLabel {
  readonly eventId = input.required<string>();
  readonly seatId = input.required<string>();

  protected readonly seat = httpResource<EventSeat>(
    () => `/api/events/${this.eventId()}/seats/${this.seatId()}`,
  );
}

@Component({
  selector: 'app-sector-label',
  template: `{{ sector.value()?.sectorName ?? 'Sector în picioare' }}`,
})
export class SectorLabel {
  readonly eventId = input.required<string>();
  readonly sectorId = input.required<string>();

  protected readonly sector = httpResource<EventSector>(
    () => `/api/events/${this.eventId()}/sectors/${this.sectorId()}`,
  );
}
