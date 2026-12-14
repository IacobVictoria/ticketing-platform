import { DecimalPipe } from '@angular/common';
import { HttpErrorResponse, httpResource } from '@angular/common/http';
import { Component, DestroyRef, computed, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { EventSummary } from '../events/event.model';
import { Reservation, ReservationService, ReservationStatus } from './reservation.service';
import { SeatLabel, SectorLabel } from './ticket-labels';

/** /reservations/:id: what the user holds, the 10-minute countdown, and the cancel button. */
@Component({
  selector: 'app-reservation-page',
  imports: [DecimalPipe, RouterLink, SeatLabel, SectorLabel],
  template: `
    @if (reservation.isLoading() && !reservation.hasValue()) {
      <p role="status">Se încarcă rezervarea...</p>
    } @else if (errorStatus() === 401) {
      <p>
        <a class="link" routerLink="/login" [queryParams]="{ returnUrl: '/reservations/' + id() }"
          >Intră în cont</a
        >
        ca să vezi rezervarea.
      </p>
    } @else if (errorStatus() === 404) {
      <h1 class="mb-4 text-3xl font-bold">Rezervarea nu există</h1>
      <p><a class="link" routerLink="/">Înapoi la evenimente</a></p>
    } @else if (reservation.error()) {
      <p role="alert" class="error-text">Nu am putut încărca rezervarea. Încearcă din nou.</p>
    } @else if (reservation.value(); as current) {
      <h1 class="mb-2 text-3xl font-bold">Rezervarea ta</h1>
      @if (event.value(); as ev) {
        <p class="mt-0 text-gray-700">
          <a class="link" [routerLink]="['/events', ev.id]">{{ ev.name }}</a>
        </p>
      }

      <ul class="mt-4 space-y-1">
        @for (line of current.seats; track line.seatId) {
          <li class="flex justify-between gap-4">
            <app-seat-label [eventId]="current.eventId" [seatId]="line.seatId" />
            <span>{{ line.price | number: '1.2-2' }} lei</span>
          </li>
        }
        @for (line of current.standingTickets; track line.sectorId) {
          <li class="flex justify-between gap-4">
            <span>
              {{ line.quantity }} ×
              <app-sector-label [eventId]="current.eventId" [sectorId]="line.sectorId" />
            </span>
            <span>{{ line.quantity * line.unitPrice | number: '1.2-2' }} lei</span>
          </li>
        }
      </ul>
      <p class="border-t border-gray-300 pt-2 text-right font-semibold">
        Total: {{ current.totalPrice | number: '1.2-2' }} lei
      </p>

      @switch (status()) {
        @case ('RESERVED') {
          <p class="rounded bg-blue-50 p-3">
            Locurile sunt ale tale încă
            <span role="timer" class="font-mono text-lg font-bold">{{ timeLeft() }}</span>
            minute. Dacă nu plătești până atunci, revin la vânzare.
          </p>
          <p class="text-gray-700">Plata online va fi disponibilă în curând.</p>
          <button class="btn-secondary" type="button" [disabled]="busy()" (click)="cancel()">
            Renunță la rezervare
          </button>
        }
        @case ('EXPIRED') {
          <p role="alert" class="rounded bg-gray-100 p-3">
            Timpul a expirat, iar locurile au revenit la vânzare.
          </p>
        }
        @case ('CANCELLED') {
          <p role="status" class="rounded bg-gray-100 p-3">Ai renunțat la această rezervare.</p>
        }
        @case ('PAID') {
          <p role="status" class="rounded bg-green-50 p-3">Rezervarea este plătită.</p>
        }
      }
      @if (cancelError()) {
        <p role="alert" class="error-text">Nu am putut anula rezervarea. Încearcă din nou.</p>
      }
    }
  `,
})
export class ReservationPage {
  /** Filled by the router from /reservations/:id */
  readonly id = input.required<string>();

  private readonly reservations = inject(ReservationService);

  protected readonly reservation = httpResource<Reservation>(
    () => `/api/reservations/${this.id()}`,
  );
  protected readonly event = httpResource<EventSummary>(() => {
    const eventId = this.reservation.value()?.eventId;
    return eventId ? `/api/events/${eventId}` : undefined;
  });

  /** "Now", moved forward every second; everything time-related is computed from it. */
  private readonly now = signal(Date.now());
  protected readonly busy = signal(false);
  protected readonly cancelError = signal(false);

  private readonly msLeft = computed(() => {
    const expiresAt = this.reservation.value()?.expiresAt;
    return expiresAt ? Math.max(Date.parse(expiresAt) - this.now(), 0) : 0;
  });

  /** Same rule as booking (Reservation.currentStatus): RESERVED with its time up is already EXPIRED. */
  protected readonly status = computed<ReservationStatus | undefined>(() => {
    const status = this.reservation.value()?.status;
    return status === 'RESERVED' && this.msLeft() === 0 ? 'EXPIRED' : status;
  });

  /** "09:41" */
  protected readonly timeLeft = computed(() => {
    const seconds = Math.ceil(this.msLeft() / 1000);
    const pad = (n: number) => String(n).padStart(2, '0');
    return `${pad(Math.floor(seconds / 60))}:${pad(seconds % 60)}`;
  });

  protected readonly errorStatus = computed(() => {
    const error = this.reservation.error();
    return error instanceof HttpErrorResponse ? error.status : undefined;
  });

  constructor() {
    const timer = setInterval(() => this.now.set(Date.now()), 1000);
    inject(DestroyRef).onDestroy(() => clearInterval(timer));
  }

  protected async cancel(): Promise<void> {
    this.busy.set(true);
    this.cancelError.set(false);
    try {
      const cancelled = await firstValueFrom(this.reservations.cancel(this.id()));
      this.reservation.set(cancelled);
    } catch {
      this.cancelError.set(true);
      this.reservation.reload();
    } finally {
      this.busy.set(false);
    }
  }
}
