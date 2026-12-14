import { HttpClient } from '@angular/common/http';
import { Service, inject } from '@angular/core';
import { Observable } from 'rxjs';

/** The shapes of the booking service (ReservationResponse, TakenSeatsResponse... over there). */

export type ReservationStatus = 'RESERVED' | 'PAID' | 'EXPIRED' | 'CANCELLED';

export interface Reservation {
  id: string;
  eventId: string;
  totalPrice: number;
  status: ReservationStatus;
  /** Until when the seats are held; the page counts down to it. */
  expiresAt: string;
  createdAt: string;
  seats: { seatId: string; price: number }[];
  standingTickets: { sectorId: string; quantity: number; unitPrice: number }[];
}

/** GET /api/taken-seats */
export interface TakenSeats {
  eventId: string;
  seatIds: string[];
}

/** GET /api/taken-standing-tickets: one entry per standing sector where someone bought tickets. */
export interface TakenStandingTickets {
  sectorId: string;
  taken: number;
}

/** At most this many seats or tickets in one reservation (the same limit as in booking). */
export const MAX_TICKETS = 10;

/** Talks to the booking service. The proxy (proxy.conf.json) sends these paths to port 8082. */
@Service()
export class ReservationService {
  private readonly http = inject(HttpClient);

  reserveSeats(eventId: string, seatIds: string[]): Observable<Reservation> {
    return this.http.post<Reservation>('/api/reservations', { eventId, seatIds });
  }

  reserveStanding(eventId: string, sectorId: string, quantity: number): Observable<Reservation> {
    return this.http.post<Reservation>('/api/reservations/standing', {
      eventId,
      sectorId,
      quantity,
    });
  }

  cancel(id: string): Observable<Reservation> {
    return this.http.post<Reservation>(`/api/reservations/${id}/cancel`, null);
  }
}
