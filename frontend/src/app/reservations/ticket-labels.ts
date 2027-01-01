import { httpResource } from '@angular/common/http';
import { Component, input } from '@angular/core';
import { EventSector } from '../events/event.model';

/**
 * Booking only knows sector ids; the sector's name comes from platform.
 * While loading (or if platform does not answer) a neutral text is shown instead.
 * (The names of numbered seats are loaded by ReservationPage itself, so it can sort them.)
 */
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
