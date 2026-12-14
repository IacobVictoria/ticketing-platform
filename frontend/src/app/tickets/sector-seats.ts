import { DecimalPipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import { Component, computed, input, output } from '@angular/core';
import { Seat } from '../events/event.model';

/**
 * The seats of one SEATED sector, row by row, as buttons: free, taken (disabled) or selected (pressed).
 * The selection itself lives in the parent (TicketShop), which gets a "toggle" for every click.
 */
@Component({
  selector: 'app-sector-seats',
  imports: [DecimalPipe],
  template: `
    <h3 class="mt-4 font-semibold">{{ name() }} – {{ price() | number: '1.2-2' }} lei / loc</h3>

    @if (seats.isLoading()) {
      <p role="status">Se încarcă locurile...</p>
    } @else if (seats.error()) {
      <p role="alert" class="error-text">Nu am putut încărca locurile acestui sector.</p>
    } @else {
      @for (row of rows(); track row.label) {
        <div class="mt-2 flex flex-wrap items-center gap-1">
          <span class="w-16 text-sm text-gray-700">Rândul {{ row.label }}</span>
          @for (seat of row.seats; track seat.id) {
            @let isTaken = taken().has(seat.id);
            @let isSelected = selected().has(seat.id);
            <button
              type="button"
              class="h-9 w-9 cursor-pointer rounded border text-sm disabled:cursor-not-allowed"
              [class]="
                isTaken
                  ? 'border-gray-300 bg-gray-300 text-gray-700'
                  : isSelected
                    ? 'border-blue-800 bg-blue-700 text-white'
                    : 'border-gray-500 bg-white hover:bg-blue-50'
              "
              [disabled]="isTaken || (!isSelected && full())"
              [attr.aria-pressed]="isSelected"
              [attr.aria-label]="
                'Rândul ' + row.label + ', locul ' + seat.seatNumber + (isTaken ? ', ocupat' : '')
              "
              (click)="toggle.emit(seat.id)"
            >
              {{ seat.seatNumber }}
            </button>
          }
        </div>
      }
    }
  `,
})
export class SectorSeats {
  readonly venueId = input.required<string>();
  readonly sectorId = input.required<string>();
  readonly name = input.required<string>();
  readonly price = input.required<number>();
  /** Seats someone else holds right now (from booking). */
  readonly taken = input.required<ReadonlySet<string>>();
  /** Seats this user picked. */
  readonly selected = input.required<ReadonlySet<string>>();
  /** True when the user already picked the maximum: the other free seats cannot be added. */
  readonly full = input(false);

  readonly toggle = output<string>();

  protected readonly seats = httpResource<Seat[]>(
    () => `/api/venues/${this.venueId()}/sectors/${this.sectorId()}/seats`,
    { defaultValue: [] },
  );

  /** [{label: 'A', seats: [...]}, ...] in the order platform returns them. */
  protected readonly rows = computed(() => {
    const rows = new Map<string, Seat[]>();
    for (const seat of this.seats.value()) {
      rows.set(seat.rowLabel, [...(rows.get(seat.rowLabel) ?? []), seat]);
    }
    return [...rows].map(([label, seats]) => ({ label, seats }));
  });
}
