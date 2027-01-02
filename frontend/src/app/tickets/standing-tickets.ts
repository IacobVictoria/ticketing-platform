import { DecimalPipe } from '@angular/common';
import { Component, computed, input, output, signal } from '@angular/core';
import { MAX_TICKETS } from '../reservations/reservation.service';

/**
 * One STANDING sector (e.g. the pitch): how many tickets are left, and a "how many?" dropdown.
 * A dropdown instead of a number field: only 1..max can be chosen, so 0, 11, empty or 2.5 cannot be sent
 * from the page at all (booking refuses them too, for requests that do not come from this page).
 */
@Component({
  selector: 'app-standing-tickets',
  imports: [DecimalPipe],
  template: `
    <h3 class="mt-4 font-semibold">{{ name() }} – {{ price() | number: '1.2-2' }} lei / bilet</h3>

    @if (left() === 0) {
      <p>Nu mai sunt bilete în acest sector.</p>
    } @else {
      <p class="text-gray-700">În picioare. Mai sunt {{ left() }} bilete.</p>
      <form class="flex items-end gap-3" (submit)="submit($event)">
        <div>
          <label class="form-label" [for]="selectId()">Câte bilete?</label>
          <select class="form-input w-24" [id]="selectId()" (change)="choose($event)">
            @for (count of options(); track count) {
              <option [value]="count" [selected]="count === quantity()">{{ count }}</option>
            }
          </select>
        </div>
        <button class="btn-primary" type="submit" [disabled]="busy() || !canReserve()">
          Rezervă biletele
        </button>
      </form>
    }
  `,
})
export class StandingTickets {
  readonly sectorId = input.required<string>();
  readonly name = input.required<string>();
  readonly price = input.required<number>();
  readonly capacity = input.required<number>();
  /** Tickets taken right now (from booking). */
  readonly taken = input.required<number>();
  /** True while a reservation is being sent, so the button cannot be clicked twice. */
  readonly busy = input(false);
  /** False when the user is not logged in (the parent shows the login link instead). */
  readonly canReserve = input(true);

  /** Emits the quantity when the user submits. */
  readonly reserve = output<number>();

  protected readonly left = computed(() => Math.max(this.capacity() - this.taken(), 0));
  /** At most 10 in one reservation, and never more than are left. */
  protected readonly maxQuantity = computed(() => Math.min(MAX_TICKETS, this.left()));
  /** The choices of the dropdown: 1, 2, ..., maxQuantity. */
  protected readonly options = computed(() =>
    Array.from({ length: this.maxQuantity() }, (_, index) => index + 1),
  );
  protected readonly selectId = computed(() => `quantity-${this.sectorId()}`);

  /** What the user picked (1 until they choose). */
  private readonly chosen = signal(1);
  /** What is shown and reserved: the choice, or less if fewer tickets are left by now. */
  protected readonly quantity = computed(() => Math.min(this.chosen(), this.maxQuantity()));

  protected choose(event: Event): void {
    this.chosen.set(Number((event.target as HTMLSelectElement).value));
  }

  protected submit(event: Event): void {
    event.preventDefault();
    this.reserve.emit(this.quantity());
  }
}
