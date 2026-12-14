import { DecimalPipe } from '@angular/common';
import { Component, computed, input, output, signal } from '@angular/core';
import { FormField, FormRoot, form, max, min, required } from '@angular/forms/signals';
import { MAX_TICKETS } from '../reservations/reservation.service';

/** One STANDING sector (e.g. the pitch): how many tickets are left, and a "how many?" form. */
@Component({
  selector: 'app-standing-tickets',
  imports: [DecimalPipe, FormField, FormRoot],
  template: `
    <h3 class="mt-4 font-semibold">{{ name() }} – {{ price() | number: '1.2-2' }} lei / bilet</h3>

    @if (left() === 0) {
      <p>Nu mai sunt bilete în acest sector.</p>
    } @else {
      <p class="text-gray-700">În picioare. Mai sunt {{ left() }} bilete.</p>
      <form [formRoot]="ticketsForm" class="flex items-end gap-3">
        <div>
          <label class="form-label" [for]="inputId()">Câte bilete?</label>
          <input
            class="form-input w-24"
            type="number"
            [id]="inputId()"
            [formField]="ticketsForm.quantity"
          />
        </div>
        <button class="btn-primary" type="submit" [disabled]="busy() || !canReserve()">
          Rezervă biletele
        </button>
      </form>
      @if (ticketsForm.quantity().invalid()) {
        <p role="alert" class="error-text">Alege între 1 și {{ maxQuantity() }} bilete.</p>
      }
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
  protected readonly maxQuantity = computed(() => Math.min(MAX_TICKETS, this.left()));
  protected readonly inputId = computed(() => `quantity-${this.sectorId()}`);

  protected readonly model = signal({ quantity: 1 });
  protected readonly ticketsForm = form(
    this.model,
    (path) => {
      required(path.quantity);
      min(path.quantity, 1);
      max(path.quantity, this.maxQuantity);
    },
    { submission: { action: async () => this.reserve.emit(this.model().quantity) } },
  );
}
