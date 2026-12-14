/** The shapes returned by /api/events and /api/venues (EventResponse, VenueResponse... in the backend). */

export interface EventSummary {
  id: string;
  name: string;
  description: string | null;
  startsAt: string;
  /** When ticket sales open (the queue starts). */
  salesStartAt: string;
  status: 'DRAFT' | 'PUBLISHED' | 'CANCELLED';
  venueId: string | null;
}

/** GET /api/events/{id}/prices: a sector without a price is not on sale. */
export interface SectorPrice {
  sectorId: string;
  price: number;
}

/** GET /api/venues/{venueId}/sectors/{sectorId}/seats */
export interface Seat {
  id: string;
  rowLabel: string;
  seatNumber: number;
}

/** GET /api/events/{id}/seats/{seatId}: one seat with its sector and price. */
export interface EventSeat {
  sectorName: string;
  rowLabel: string;
  seatNumber: number;
}

/** GET /api/events/{id}/sectors/{sectorId}: one sector with its price. */
export interface EventSector {
  sectorName: string;
}

export interface Venue {
  id: string;
  name: string;
  city: string;
  address: string;
}

export interface Sector {
  id: string;
  name: string;
  kind: 'SEATED' | 'STANDING';
  capacity: number;
}

export interface VenueDetails extends Venue {
  totalCapacity: number;
  sectors: Sector[];
}
