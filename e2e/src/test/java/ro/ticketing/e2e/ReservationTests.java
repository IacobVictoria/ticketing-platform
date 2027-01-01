package ro.ticketing.e2e;

import com.microsoft.playwright.APIRequestContext;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.junit.UsePlaywright;
import org.junit.jupiter.api.Test;
import ro.ticketing.e2e.pages.EventPage;
import ro.ticketing.e2e.pages.LoginPage;
import ro.ticketing.e2e.pages.ReservationPage;

import java.util.regex.Pattern;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

/**
 * TKT-142: reserving seats end to end (Ziua 4): pick -> reserve -> the reservation page -> cancel or expire.
 * Booking must run with the queue off (app.queue.enabled=false), otherwise reservations get 403.
 */
@UsePlaywright(AppOptions.class)
class ReservationTests {

    /** TC-1 + TC-7 + TC-8: the happy path, with the total checked on both pages. */
    @Test
    void aLoggedInUserReservesSeveralSeats(Page page, APIRequestContext request) {
        String eventId = TestApi.createEvent(request, "Rezervare E2E " + System.nanoTime(), true);
        String ana = TestApi.verifiedUser(request, "Ana");
        new LoginPage(page).logInAs(ana, TestApi.USER_PASSWORD);

        EventPage event = new EventPage(page).open(eventId);
        event.pickSeats("A", 3, 4, 5);
        assertThat(event.selectionSummary()).hasText("3 locuri alese, total 750,00 lei");
        event.reserveSeatsButton().click();

        ReservationPage reservation = new ReservationPage(page);
        assertThat(page).hasURL(Pattern.compile("/reservations/[0-9a-f-]{36}$"));
        assertThat(reservation.heading()).isVisible();
        // exactly the 3 seats, in the order a person reads them (row, then number), each at its price.
        // With an array, containsText checks the lines one by one, in this order.
        assertThat(reservation.lines()).containsText(new String[] {
                "Tribuna 1, rândul A, locul 3 250,00 lei",
                "Tribuna 1, rândul A, locul 4 250,00 lei",
                "Tribuna 1, rândul A, locul 5 250,00 lei"});
        assertThat(reservation.total()).hasText("Total: 750,00 lei");
        // 10 minutes minus the few seconds the test took: "09:5x"
        assertThat(reservation.timer()).hasText(Pattern.compile("^09:\\d\\d$"));

        // the seats are now taken for everybody (the map reads them from booking)
        event.open(eventId);
        assertThat(event.seat("A", 3)).isDisabled();
        assertThat(event.seat("A", 5)).isDisabled();
    }

    /**
     * TC-11 + the 409 from refinement: Ana and Bogdan want the same seat at the same time.
     * Two BrowserContexts = two separate browsers (own cookies, own login), like two people on two laptops.
     */
    @Test
    void whenTwoUsersWantTheSameSeatOnlyTheFirstGetsIt(Page page, Browser browser, APIRequestContext request) {
        String eventId = TestApi.createEvent(request, "Conflict E2E " + System.nanoTime(), true);
        String ana = TestApi.verifiedUser(request, "Ana");
        String bogdan = TestApi.verifiedUser(request, "Bogdan");

        try (BrowserContext bogdansBrowser = browser.newContext(
                new Browser.NewContextOptions().setBaseURL(AppOptions.BASE_URL))) {
            Page bogdansPage = bogdansBrowser.newPage();

            // both log in and pick seat A7 while it is still free; Bogdan also wants A9
            new LoginPage(page).logInAs(ana, TestApi.USER_PASSWORD);
            EventPage anasEvent = new EventPage(page).open(eventId).pickSeats("A", 7);
            new LoginPage(bogdansPage).logInAs(bogdan, TestApi.USER_PASSWORD);
            EventPage bogdansEvent = new EventPage(bogdansPage).open(eventId).pickSeats("A", 7, 9);

            // Ana is faster
            anasEvent.reserveSeatsButton().click();
            assertThat(page).hasURL(Pattern.compile("/reservations/"));

            // Bogdan's map is from before Ana's reservation, so he can still press the button
            bogdansEvent.reserveSeatsButton().click();

            // the message names the seat Ana took (A7), not A9, and says nothing was reserved
            assertThat(bogdansEvent.error()).hasText("Nu am rezervat niciun loc: Tribuna 1, rândul A, locul 7 "
                    + "tocmai a fost rezervat de altcineva. Celelalte locuri au rămas selectate: "
                    + "apasă „Rezervă locurile” din nou sau alege altele.");
            assertThat(bogdansPage).hasURL("http://localhost:4200/events/" + eventId);
            // the map was reloaded: A7 shows as taken now
            assertThat(bogdansEvent.seat("A", 7)).isDisabled();
            // all or nothing: A9 was NOT reserved for Bogdan; it is free and still in his selection
            assertThat(bogdansEvent.seat("A", 9)).isEnabled();
            assertThat(bogdansEvent.selectionSummary()).hasText("1 loc ales, total 250,00 lei");

            // the strongest proof that A9 was free: Bogdan reserves it with one more click
            bogdansEvent.reserveSeatsButton().click();
            ReservationPage bogdansReservation = new ReservationPage(bogdansPage);
            assertThat(bogdansPage).hasURL(Pattern.compile("/reservations/"));
            assertThat(bogdansReservation.lines()).containsText(new String[] {"Tribuna 1, rândul A, locul 9"});
        }
    }

    /** TC-14: cancelling gives the seats back at once, not after 10 minutes. */
    @Test
    void cancellingFreesTheSeatsAtOnce(Page page, APIRequestContext request) {
        String eventId = TestApi.createEvent(request, "Anulare E2E " + System.nanoTime(), true);
        String ana = TestApi.verifiedUser(request, "Ana");
        new LoginPage(page).logInAs(ana, TestApi.USER_PASSWORD);

        EventPage event = new EventPage(page).open(eventId);
        event.pickSeats("A", 1);
        event.reserveSeatsButton().click();

        ReservationPage reservation = new ReservationPage(page);
        reservation.cancelButton().click();

        assertThat(reservation.cancelledMessage()).isVisible();
        assertThat(reservation.cancelButton()).isHidden();
        assertThat(reservation.timer()).isHidden();

        event.open(eventId);
        assertThat(event.seat("A", 1)).hasAccessibleName("Rândul A, locul 1");
        assertThat(event.seat("A", 1)).isEnabled();
    }

    /**
     * TC-10 (UI): after 10 minutes the page says the time is up. We do not wait 10 minutes:
     * page.clock() replaces the browser's clock (Date.now, setInterval...) and lets the test move it forward.
     * This checks only what the user sees; that booking really frees the seats is tested in booking's own tests.
     */
    @Test
    void theReservationPageShowsWhenTheTimeIsUp(Page page, APIRequestContext request) {
        String eventId = TestApi.createEvent(request, "Expirare E2E " + System.nanoTime(), true);
        String ana = TestApi.verifiedUser(request, "Ana");
        // must be called before the app loads, so Angular uses the fake clock from the start
        page.clock().install();
        new LoginPage(page).logInAs(ana, TestApi.USER_PASSWORD);

        EventPage event = new EventPage(page).open(eventId);
        event.pickSeats("A", 2);
        event.reserveSeatsButton().click();

        ReservationPage reservation = new ReservationPage(page);
        assertThat(reservation.timer()).isVisible();
        assertThat(reservation.expiredMessage()).isHidden();

        // jump 10 minutes ahead in the browser (the backend's clock does not move)
        page.clock().fastForward(10 * 60 * 1000);

        assertThat(reservation.expiredMessage()).isVisible();
        assertThat(reservation.timer()).isHidden();
        assertThat(reservation.cancelButton()).isHidden();
    }
}
