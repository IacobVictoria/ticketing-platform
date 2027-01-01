import { DecimalPipe } from '@angular/common';
import { HttpClient, HttpErrorResponse, httpResource } from '@angular/common/http';
import { Component, computed, inject, input, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { Observable, firstValueFrom } from 'rxjs';
import { AuthService, errorCode } from '../auth/auth.service';
import { EventSeat, EventSummary, SectorPrice, VenueDetails } from '../events/event.model';
import {
  MAX_TICKETS,
  Reservation,
  ReservationService,
  TakenSeats,
  TakenStandingTickets,
} from '../reservations/reservation.service';
import { SectorSeats } from './sector-seats';
import { StandingTickets } from './standing-tickets';

/**
 * Buying tickets for one event: the seat map of every SEATED sector and a form for every STANDING one.
 * Only sectors with a price are on sale. After a successful reservation, goes to its page (the countdown).
 */
@Component({
  selector: 'app-ticket-shop',
  imports: [DecimalPipe, RouterLink, SectorSeats, StandingTickets],
  template: `
    <h2 class="mt-6 text-xl font-bold">Bilete</h2>

    @if (!auth.isLoggedIn()) {
      <p class="rounded bg-blue-50 p-3">
        <a class="link" routerLink="/login" [queryParams]="{ returnUrl: '/events/' + event().id }"
          >Intră în cont</a
        >
        ca să rezervi bilete.
      </p>
    }

    @if (error(); as message) {
      <p role="alert" class="error-text">{{ message }}</p>
    }

    @if (prices.isLoading()) {
      <p role="status">Se încarcă biletele...</p>
    } @else if (sectorsOnSale().length === 0) {
      <p>Momentan nu sunt bilete de vânzare.</p>
    } @else {
      @for (sector of sectorsOnSale(); track sector.id) {
        @if (sector.kind === 'SEATED') {
          <app-sector-seats
            [venueId]="venue().id"
            [sectorId]="sector.id"
            [name]="sector.name"
            [price]="sector.price"
            [taken]="takenSeatIds()"
            [selected]="selected()"
            [full]="selected().size >= maxTickets"
            (toggle)="toggleSeat($event, sector.price)"
          />
        } @else {
          <app-standing-tickets
            [sectorId]="sector.id"
            [name]="sector.name"
            [price]="sector.price"
            [capacity]="sector.capacity"
            [taken]="takenStanding().get(sector.id) ?? 0"
            [busy]="busy()"
            [canReserve]="auth.isLoggedIn()"
            (reserve)="reserveStanding(sector.id, $event)"
          />
        }
      }

      @if (selected().size > 0) {
        <div class="sticky bottom-0 mt-6 border-t border-gray-300 bg-white py-3">
          <p class="mt-0" aria-live="polite">
            {{ selected().size }} {{ selected().size === 1 ? 'loc ales' : 'locuri alese' }}, total
            {{ selectedTotal() | number: '1.2-2' }} lei
            @if (selected().size >= maxTickets) {
              <span class="block text-gray-700">Poți alege cel mult {{ maxTickets }} locuri.</span>
            }
          </p>
          <button
            class="btn-primary"
            type="button"
            [disabled]="busy() || !auth.isLoggedIn()"
            (click)="reserveSeats()"
          >
            Rezervă locurile
          </button>
          <button class="btn-secondary ml-2" type="button" (click)="clearSelection()">
            Renunță
          </button>
        </div>
      }
    }
  `,
})
export class TicketShop {
  readonly event = input.required<EventSummary>();
  readonly venue = input.required<VenueDetails>();

  protected readonly auth = inject(AuthService);
  private readonly reservations = inject(ReservationService);
  private readonly router = inject(Router);
  private readonly http = inject(HttpClient);

  protected readonly maxTickets = MAX_TICKETS;

  protected readonly prices = httpResource<SectorPrice[]>(
    () => `/api/events/${this.event().id}/prices`,
    { defaultValue: [] },
  );
  protected readonly takenSeats = httpResource<TakenSeats>(() => ({
    url: '/api/taken-seats',
    params: { eventId: this.event().id },
  }));
  protected readonly takenStandingTickets = httpResource<TakenStandingTickets[]>(
    () => ({ url: '/api/taken-standing-tickets', params: { eventId: this.event().id } }),
    { defaultValue: [] },
  );

  /** The seats this user picked on the map: seatId → price of its sector. */
  private readonly picked = signal<ReadonlyMap<string, number>>(new Map());
  /** Just the ids, for the map buttons. */
  protected readonly selected = computed<ReadonlySet<string>>(() => new Set(this.picked().keys()));
  protected readonly selectedTotal = computed(() =>
    [...this.picked().values()].reduce((sum, price) => sum + price, 0),
  );
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);

  /** The venue's sectors that have a price for this event, with that price. */
  protected readonly sectorsOnSale = computed(() => {
    const priceOf = new Map(this.prices.value().map((p) => [p.sectorId, p.price]));
    return this.venue()
      .sectors.filter((sector) => priceOf.has(sector.id))
      .map((sector) => ({ ...sector, price: priceOf.get(sector.id) ?? 0 }));
  });

  protected readonly takenSeatIds = computed<ReadonlySet<string>>(
    () => new Set(this.takenSeats.value()?.seatIds ?? []),
  );
  protected readonly takenStanding = computed(
    () => new Map(this.takenStandingTickets.value().map((t) => [t.sectorId, t.taken])),
  );

  protected toggleSeat(seatId: string, price: number): void {
    const next = new Map(this.picked());
    if (next.has(seatId)) {
      next.delete(seatId);
    } else if (next.size < MAX_TICKETS) {
      next.set(seatId, price);
    }
    this.picked.set(next);
  }

  protected clearSelection(): void {
    this.picked.set(new Map());
  }

  protected reserveSeats(): Promise<void> {
    return this.reserve(this.reservations.reserveSeats(this.event().id, [...this.selected()]));
  }

  protected reserveStanding(sectorId: string, quantity: number): Promise<void> {
    return this.reserve(this.reservations.reserveStanding(this.event().id, sectorId, quantity));
  }

  private async reserve(request: Observable<Reservation>): Promise<void> {
    this.error.set(null);
    this.busy.set(true);
    try {
      const reservation = await firstValueFrom(request);
      await this.router.navigate(['/reservations', reservation.id]);
    } catch (error) {
      // someone was faster: show the map as it is now and let the user pick again
      this.clearSelection();
      this.takenSeats.reload();
      this.takenStandingTickets.reload();
      const code = errorCode(error);
      if (code === 'SEAT_ALREADY_RESERVED') {
        this.error.set(this.takenSeatsMessage(await this.takenSeatNames(error)));
      } else {
        this.error.set(this.messageFor(code));
      }
    } finally {
      this.busy.set(false);
    }
  }

  /**
   * Booking says which seats were taken (409 with "takenSeatIds"); their names come from platform.
   * Returns [] when booking did not say or platform did not answer: then the general message is shown.
   */
  private async takenSeatNames(error: unknown): Promise<string[]> {
    const ids: unknown = error instanceof HttpErrorResponse ? error.error?.takenSeatIds : undefined;
    if (!Array.isArray(ids) || ids.length === 0) {
      return [];
    }
    try {
      const seats = await Promise.all(
        ids.map((id) =>
          firstValueFrom(this.http.get<EventSeat>(`/api/events/${this.event().id}/seats/${id}`)),
        ),
      );
      return seats.map((s) => `${s.sectorName}, rândul ${s.rowLabel}, locul ${s.seatNumber}`);
    } catch {
      return [];
    }
  }

  /** Says that nothing was reserved (all or nothing) and, when known, which seats someone else took. */
  private takenSeatsMessage(names: string[]): string {
    if (names.length === 1) {
      return `Nu am rezervat niciun loc: ${names[0]} tocmai a fost rezervat de altcineva. Harta s-a actualizat, alege din nou.`;
    }
    if (names.length > 1) {
      return `Nu am rezervat niciun loc: ${names.join('; ')} tocmai au fost rezervate de altcineva. Harta s-a actualizat, alege din nou.`;
    }
    return this.messageFor('SEAT_ALREADY_RESERVED');
  }

  private messageFor(code: string | undefined): string {
    switch (code) {
      case 'SEAT_ALREADY_RESERVED':
        return 'Nu am rezervat niciun loc: cel puțin unul dintre ele tocmai a fost rezervat de altcineva. Harta s-a actualizat, alege din nou.';
      case 'SECTOR_SOLD_OUT':
        return 'Nu mai sunt destule bilete în acest sector.';
      case 'SALES_NOT_STARTED':
        return 'Vânzarea biletelor nu a început încă.';
      case 'EVENT_NOT_ON_SALE':
        return 'Biletele pentru acest eveniment nu mai sunt de vânzare.';
      default:
        return 'Nu am putut face rezervarea. Încearcă din nou.';
    }
  }
}
