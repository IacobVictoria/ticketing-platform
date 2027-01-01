import { registerLocaleData } from '@angular/common';
import { provideHttpClient } from '@angular/common/http';
import localeRo from '@angular/common/locales/ro';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { LOCALE_ID } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Reservation } from './reservation.service';
import { ReservationPage } from './reservation-page';

// prices are shown the Romanian way (500,00), as in the app
registerLocaleData(localeRo);
/** A reservation of 2 seats that expires this many seconds from now. */
function reservation(secondsLeft: number, status: Reservation['status'] = 'RESERVED'): Reservation {
  return {
    id: 'r1',
    eventId: 'e1',
    totalPrice: 500,
    status,
    expiresAt: new Date(Date.now() + secondsLeft * 1000).toISOString(),
    createdAt: new Date().toISOString(),
    seats: [
      { seatId: 's1', price: 250 },
      { seatId: 's2', price: 250 },
    ],
    standingTickets: [],
  };
}

describe('ReservationPage', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: LOCALE_ID, useValue: 'ro' },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
  });

  async function renderPage(answer: Reservation) {
    const fixture = TestBed.createComponent(ReservationPage);
    fixture.componentRef.setInput('id', 'r1');
    TestBed.tick();
    backend.expectOne('/api/reservations/r1').flush(answer);
    await settle();
    // the seat names come from platform
    backend
      .expectOne('/api/events/e1/seats/s1')
      .flush({ sectorName: 'Tribuna 1', rowLabel: 'A', seatNumber: 1 });
    backend
      .expectOne('/api/events/e1/seats/s2')
      .flush({ sectorName: 'Tribuna 1', rowLabel: 'A', seatNumber: 2 });
    backend.expectOne('/api/events/e1').flush({ id: 'e1', name: 'Concert de primăvară' });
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

  it('shows the seats, the total and the time left', async () => {
    const fixture = await renderPage(reservation(9 * 60 + 41));
    const text = ((fixture.nativeElement as HTMLElement).textContent ?? '').replace(/\s+/g, ' ');

    expect(text).toContain('Concert de primăvară');
    expect(text).toContain('Tribuna 1, rândul A, locul 2');
    expect(text).toContain('Total: 500,00 lei');
    // 09:41 or 09:40, depending on how fast the test runs
    expect(text).toMatch(/09:4[01]/);
  });

  it('lists the seats by sector, row and number, whatever order booking returns them in', async () => {
    const fixture = TestBed.createComponent(ReservationPage);
    fixture.componentRef.setInput('id', 'r1');
    TestBed.tick();
    backend.expectOne('/api/reservations/r1').flush({
      ...reservation(300),
      seats: [
        { seatId: 'b1', price: 250 },
        { seatId: 'a10', price: 250 },
        { seatId: 'a3', price: 250 },
      ],
    });
    await settle();
    backend
      .expectOne('/api/events/e1/seats/b1')
      .flush({ sectorName: 'Tribuna 1', rowLabel: 'B', seatNumber: 1 });
    backend
      .expectOne('/api/events/e1/seats/a10')
      .flush({ sectorName: 'Tribuna 1', rowLabel: 'A', seatNumber: 10 });
    backend
      .expectOne('/api/events/e1/seats/a3')
      .flush({ sectorName: 'Tribuna 1', rowLabel: 'A', seatNumber: 3 });
    backend.expectOne('/api/events/e1').flush({ id: 'e1', name: 'Concert de primăvară' });
    await settle();

    const lines = [...(fixture.nativeElement as HTMLElement).querySelectorAll('li')].map((li) =>
      (li.textContent ?? '').replace(/\s+/g, ' ').trim(),
    );
    // A3 before A10 (numbers, not text: "10" < "3" as text), and row A before row B
    expect(lines).toEqual([
      'Tribuna 1, rândul A, locul 3 250,00 lei',
      'Tribuna 1, rândul A, locul 10 250,00 lei',
      'Tribuna 1, rândul B, locul 1 250,00 lei',
    ]);
  });

  it('shows a reservation past its time as expired, even if booking still says RESERVED', async () => {
    const fixture = await renderPage(reservation(-5));
    const text = ((fixture.nativeElement as HTMLElement).textContent ?? '').replace(/\s+/g, ' ');

    expect(text).toContain('Timpul a expirat');
    expect(text).not.toContain('Renunță la rezervare');
  });

  it('cancels the reservation', async () => {
    const fixture = await renderPage(reservation(300));
    const page = fixture.nativeElement as HTMLElement;

    const cancel = [...page.querySelectorAll('button')].find((b) =>
      b.textContent?.includes('Renunță la rezervare'),
    ) as HTMLButtonElement;
    cancel.click();
    backend.expectOne('/api/reservations/r1/cancel').flush(reservation(300, 'CANCELLED'));
    await settle();

    expect(page.textContent).toContain('Ai renunțat la această rezervare');
  });

  it('explains a reservation that does not exist (or belongs to someone else)', async () => {
    const fixture = TestBed.createComponent(ReservationPage);
    fixture.componentRef.setInput('id', 'r1');
    TestBed.tick();
    backend
      .expectOne('/api/reservations/r1')
      .flush({ code: 'RESERVATION_NOT_FOUND' }, { status: 404, statusText: 'Not Found' });
    await settle();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Rezervarea nu există');
  });
});
