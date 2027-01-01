package ro.ticketing.e2e;

import com.microsoft.playwright.APIRequestContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.junit.UsePlaywright;
import org.junit.jupiter.api.Test;
import ro.ticketing.e2e.pages.EventPage;
import ro.ticketing.e2e.pages.LoginPage;
import ro.ticketing.e2e.pages.ReservationPage;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The standing sector (Gazon: 150 lei, 5000 places): no seat map, the user types how many tickets.
 * Booking must run with the queue off (app.queue.enabled=false), otherwise reservations get 403.
 */
@UsePlaywright(AppOptions.class)
class StandingTicketsTests {

    /** Happy path: 3 tickets -> the reservation shows "3 × Gazon" for 450 lei, and 3 fewer are left. */
    @Test
    void aLoggedInUserReservesTicketsOnTheLawn(Page page, APIRequestContext request) {
        String eventId = TestApi.createEvent(request, "Gazon E2E " + System.nanoTime(), true);
        String ana = TestApi.verifiedUser(request, "Ana");
        new LoginPage(page).logInAs(ana, TestApi.USER_PASSWORD);

        EventPage event = new EventPage(page).open(eventId);
        // guard assertion: a new event, so all 5000 are still there
        assertThat(page.getByText("Mai sunt 5000 bilete.")).isVisible();
        event.quantityInput().fill("3");
        event.reserveTicketsButton().click();

        ReservationPage reservation = new ReservationPage(page);
        assertThat(page).hasURL(Pattern.compile("/reservations/[0-9a-f-]{36}$"));
        assertThat(reservation.lines()).hasCount(1);
        assertThat(reservation.lines().first()).containsText("3 × Gazon");
        assertThat(reservation.lines().first()).containsText("450,00 lei");
        assertThat(reservation.total()).hasText("Total: 450,00 lei");
        assertThat(reservation.timer()).hasText(Pattern.compile("^09:\\d\\d$"));

        // the 3 tickets are held for everybody: the counter on the event page went down
        event.open(eventId);
        assertThat(page.getByText("Mai sunt 4997 bilete.")).isVisible();
    }

    /**
     * Boundary values of "Câte bilete?": 1 and 10 are the smallest and largest allowed, 0 and 11 the first
     * ones outside, and an empty field is also wrong. A wrong value shows the rule and sends nothing.
     */
    @Test
    void theQuantityMustBeBetweenOneAndTen(Page page, APIRequestContext request) {
        String eventId = TestApi.createEvent(request, "Gazon limite E2E " + System.nanoTime(), true);
        String ana = TestApi.verifiedUser(request, "Ana");
        new LoginPage(page).logInAs(ana, TestApi.USER_PASSWORD);

        EventPage event = new EventPage(page).open(eventId);
        var rule = page.getByText("Alege între 1 și 10 bilete.");

        // inside the limits: no message
        event.quantityInput().fill("1");
        assertThat(rule).isHidden();
        event.quantityInput().fill("10");
        assertThat(rule).isHidden();

        // outside: the message appears
        event.quantityInput().fill("0");
        assertThat(rule).isVisible();
        event.quantityInput().fill("");
        assertThat(rule).isVisible();
        event.quantityInput().fill("11");
        assertThat(rule).isVisible();

        // and pressing the button with 11 reserves nothing: the user stays on the event page, all 5000 are left.
        // Booking would refuse 11 too (400), so to know it was the PAGE that stopped it, we also listen to the
        // network: not a single reservation request may leave the browser.
        List<String> reservationRequests = new ArrayList<>();
        page.onRequest(sent -> {
            if (sent.url().contains("/api/reservations/standing")) {
                reservationRequests.add(sent.url());
            }
        });
        event.reserveTicketsButton().click();
        assertThat(page).hasURL("http://localhost:4200/events/" + eventId);
        assertThat(page.getByText("Mai sunt 5000 bilete.")).isVisible();
        assertEquals(0, reservationRequests.size(), "the page sent a reservation for 11 tickets");
    }
}
