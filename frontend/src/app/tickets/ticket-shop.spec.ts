import { registerLocaleData } from '@angular/common';
import { provideHttpClient } from '@angular/common/http';
import localeRo from '@angular/common/locales/ro';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { LOCALE_ID, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { AuthService } from '../auth/auth.service';
import { EventSummary, VenueDetails } from '../events/event.model';
import { TicketShop } from './ticket-shop';

// prices are shown the Romanian way (500,00), as in the app
registerLocaleData(localeRo);
const event: EventSummary = {
  id: 'e1',
  name: 'Concert',
  description: null,
  startsAt: '2027-04-02T17:00:00Z',
  salesStartAt: '2026-01-01T00:00:00Z',
  status: 'PUBLISHED',
  venueId: 'v1',
};

const venue: VenueDetails = {
  id: 'v1',
  name: 'Arena',
  city: 'Cluj',
  address: 'Str. 1',
  totalCapacity: 1003,
  sectors: [
    { id: 'tribune', name: 'Tribuna 1', kind: 'SEATED', capacity: 3 },
    { id: 'lawn', name: 'Gazon', kind: 'STANDING', capacity: 100 },
    { id: 'vip', name: 'VIP', kind: 'SEATED', capacity: 10 },
  ],
};

describe('TicketShop', () => {
  let backend: HttpTestingController;
  const loggedIn = signal(true);

  beforeEach(() => {
    loggedIn.set(true);
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: LOCALE_ID, useValue: 'ro' },
        // only isLoggedIn is used by the shop
        { provide: AuthService, useValue: { isLoggedIn: loggedIn } },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
  });

  /** Renders the shop and answers its requests: tribune and lawn have prices, VIP does not. */
  async function renderShop(takenSeatIds: string[] = [], takenOnLawn = 0) {
    const fixture = TestBed.createComponent(TicketShop);
    fixture.componentRef.setInput('event', event);
    fixture.componentRef.setInput('venue', venue);
    TestBed.tick();

    backend.expectOne('/api/events/e1/prices').flush([
      { sectorId: 'tribune', price: 250 },
      { sectorId: 'lawn', price: 150 },
    ]);
    backend
      .expectOne('/api/taken-seats?eventId=e1')
      .flush({ eventId: 'e1', seatIds: takenSeatIds });
    backend
      .expectOne('/api/taken-standing-tickets?eventId=e1')
      .flush(takenOnLawn ? [{ sectorId: 'lawn', taken: takenOnLawn }] : []);
    await settle();

    backend.expectOne('/api/venues/v1/sectors/tribune/seats').flush([
      { id: 's1', rowLabel: 'A', seatNumber: 1 },
      { id: 's2', rowLabel: 'A', seatNumber: 2 },
      { id: 's3', rowLabel: 'A', seatNumber: 3 },
    ]);
    await settle();
    return fixture;
  }

  /**
   * Lets the HTTP answers reach the resources, then updates the template. Not whenStable(): it would wait
   * for the requests the test has not answered yet (e.g. the seats of a sector).
   */
  async function settle() {
    await new Promise((resolve) => setTimeout(resolve));
    TestBed.tick();
  }

  function seatButton(element: HTMLElement, label: string): HTMLButtonElement {
    return element.querySelector(`button[aria-label^="${label}"]`) as HTMLButtonElement;
  }

  function buttonWithText(element: HTMLElement, text: string): HTMLButtonElement {
    return [...element.querySelectorAll('button')].find((b) =>
      b.textContent?.includes(text),
    ) as HTMLButtonElement;
  }

  it('shows only the sectors with a price, and taken seats as disabled', async () => {
    const fixture = await renderShop(['s2']);
    const page = fixture.nativeElement as HTMLElement;

    expect(page.textContent).toContain('Tribuna 1');
    expect(page.textContent).toContain('Gazon');
    expect(page.textContent).not.toContain('VIP');
    expect(seatButton(page, 'Rândul A, locul 1').disabled).toBe(false);
    expect(seatButton(page, 'Rândul A, locul 2').disabled).toBe(true);
    expect(seatButton(page, 'Rândul A, locul 2').getAttribute('aria-label')).toContain('ocupat');
  });

  it('reserves the picked seats and goes to the reservation', async () => {
    const fixture = await renderShop();
    const page = fixture.nativeElement as HTMLElement;
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    seatButton(page, 'Rândul A, locul 1').click();
    seatButton(page, 'Rândul A, locul 3').click();
    await settle();

    expect(seatButton(page, 'Rândul A, locul 1').getAttribute('aria-pressed')).toBe('true');
    expect(page.textContent?.replace(/\s+/g, ' ')).toContain('2 locuri alese, total 500,00 lei');

    buttonWithText(page, 'Rezervă locurile').click();
    const request = backend.expectOne('/api/reservations');
    expect(request.request.body).toEqual({ eventId: 'e1', seatIds: ['s1', 's3'] });
    request.flush({ id: 'r1' });
    await settle();

    expect(navigate).toHaveBeenCalledWith(['/reservations', 'r1']);
  });

  it('explains a seat someone else just took and reloads the map', async () => {
    const fixture = await renderShop();
    const page = fixture.nativeElement as HTMLElement;

    seatButton(page, 'Rândul A, locul 1').click();
    await settle();
    buttonWithText(page, 'Rezervă locurile').click();
    backend
      .expectOne('/api/reservations')
      .flush({ code: 'SEAT_ALREADY_RESERVED' }, { status: 409, statusText: 'Conflict' });
    await settle();

    expect(page.textContent).toContain('tocmai a fost rezervat de altcineva');
    backend.expectOne('/api/taken-seats?eventId=e1').flush({ eventId: 'e1', seatIds: ['s1'] });
    backend.expectOne('/api/taken-standing-tickets?eventId=e1').flush([]);
    await settle();

    expect(seatButton(page, 'Rândul A, locul 1').disabled).toBe(true);
    expect(page.textContent).not.toContain('loc ales');
  });

  it('names the seat someone else took and keeps the free ones selected', async () => {
    const fixture = await renderShop();
    const page = fixture.nativeElement as HTMLElement;

    seatButton(page, 'Rândul A, locul 1').click();
    seatButton(page, 'Rândul A, locul 2').click();
    await settle();
    buttonWithText(page, 'Rezervă locurile').click();
    backend
      .expectOne('/api/reservations')
      .flush(
        { code: 'SEAT_ALREADY_RESERVED', takenSeatIds: ['s1'] },
        { status: 409, statusText: 'Conflict' },
      );
    await settle();
    // the name of the taken seat comes from platform
    backend
      .expectOne('/api/events/e1/seats/s1')
      .flush({ sectorName: 'Tribuna 1', rowLabel: 'A', seatNumber: 1 });
    backend.expectOne('/api/taken-seats?eventId=e1').flush({ eventId: 'e1', seatIds: ['s1'] });
    backend.expectOne('/api/taken-standing-tickets?eventId=e1').flush([]);
    await settle();

    const text = page.textContent?.replace(/\s+/g, ' ');
    expect(text).toContain(
      'Nu am rezervat niciun loc: Tribuna 1, rândul A, locul 1 tocmai a fost rezervat de altcineva. ' +
        'Celelalte locuri au rămas selectate',
    );
    // only the taken seat left the selection: s2 is still picked, ready to be reserved again
    expect(seatButton(page, 'Rândul A, locul 1').disabled).toBe(true);
    expect(seatButton(page, 'Rândul A, locul 2').getAttribute('aria-pressed')).toBe('true');
    expect(text).toContain('1 loc ales, total 250,00 lei');
  });

  it('starts the selection over when every picked seat was taken', async () => {
    const fixture = await renderShop();
    const page = fixture.nativeElement as HTMLElement;

    seatButton(page, 'Rândul A, locul 1').click();
    seatButton(page, 'Rândul A, locul 2').click();
    await settle();
    buttonWithText(page, 'Rezervă locurile').click();
    // both seats are in takenSeatIds: nothing of the selection is still free
    backend
      .expectOne('/api/reservations')
      .flush(
        { code: 'SEAT_ALREADY_RESERVED', takenSeatIds: ['s1', 's2'] },
        { status: 409, statusText: 'Conflict' },
      );
    await settle();
    backend
      .expectOne('/api/events/e1/seats/s1')
      .flush({ sectorName: 'Tribuna 1', rowLabel: 'A', seatNumber: 1 });
    backend
      .expectOne('/api/events/e1/seats/s2')
      .flush({ sectorName: 'Tribuna 1', rowLabel: 'A', seatNumber: 2 });
    backend
      .expectOne('/api/taken-seats?eventId=e1')
      .flush({ eventId: 'e1', seatIds: ['s1', 's2'] });
    backend.expectOne('/api/taken-standing-tickets?eventId=e1').flush([]);
    await settle();

    const text = page.textContent?.replace(/\s+/g, ' ');
    // both named, plural, and "pick again" (not "the other seats stayed selected": there are none)
    expect(text).toContain(
      'Nu am rezervat niciun loc: Tribuna 1, rândul A, locul 1; Tribuna 1, rândul A, locul 2 ' +
        'tocmai au fost rezervate de altcineva. Harta s-a actualizat, alege din nou.',
    );
    expect(text).not.toContain('loc ales');
    expect(text).not.toContain('au rămas selectate');
  });

  it('shows the tickets left on the lawn and reserves a quantity', async () => {
    const fixture = await renderShop([], 97);
    const page = fixture.nativeElement as HTMLElement;
    vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    expect(page.textContent).toContain('Mai sunt 3 bilete');

    // only 3 are left, so the dropdown offers 1, 2 and 3: nothing more can be chosen
    const quantity = page.querySelector('#quantity-lawn') as HTMLSelectElement;
    expect([...quantity.options].map((option) => option.value)).toEqual(['1', '2', '3']);

    quantity.value = '2';
    quantity.dispatchEvent(new Event('change'));
    buttonWithText(page, 'Rezervă biletele').click();
    await settle();

    const request = backend.expectOne('/api/reservations/standing');
    expect(request.request.body).toEqual({ eventId: 'e1', sectorId: 'lawn', quantity: 2 });
  });

  it('offers at most 10 tickets on the lawn, even when many more are left', async () => {
    const fixture = await renderShop([], 0);
    const page = fixture.nativeElement as HTMLElement;

    const quantity = page.querySelector('#quantity-lawn') as HTMLSelectElement;
    const values = [...quantity.options].map((option) => option.value);
    expect(values).toEqual(['1', '2', '3', '4', '5', '6', '7', '8', '9', '10']);
    // starts at 1
    expect(quantity.value).toBe('1');
  });

  it('asks a visitor to log in before reserving', async () => {
    loggedIn.set(false);
    const fixture = await renderShop();
    const page = fixture.nativeElement as HTMLElement;

    expect(page.textContent).toContain('ca să rezervi bilete');
    seatButton(page, 'Rândul A, locul 1').click();
    await settle();
    expect(buttonWithText(page, 'Rezervă locurile').disabled).toBe(true);
  });
});
