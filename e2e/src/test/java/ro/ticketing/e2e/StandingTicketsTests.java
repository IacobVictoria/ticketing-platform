package ro.ticketing.e2e;

import com.microsoft.playwright.APIRequestContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.junit.UsePlaywright;
import org.junit.jupiter.api.Test;
import ro.ticketing.e2e.pages.EventPage;
import ro.ticketing.e2e.pages.LoginPage;
import ro.ticketing.e2e.pages.ReservationPage;

import java.util.regex.Pattern;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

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
        event.quantitySelect().selectOption("3");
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
     * Boundary values of "Câte bilete?": it is a dropdown, so 0, 11, empty or 2.5 cannot even be chosen here
     * (booking refusing them is tested in booking's API tests). What the page must do: offer exactly 1..10,
     * start at 1, and really reserve the largest choice.
     */
    @Test
    void theDropdownOffersOneToTenTickets(Page page, APIRequestContext request) {
        String eventId = TestApi.createEvent(request, "Gazon limite E2E " + System.nanoTime(), true);
        String ana = TestApi.verifiedUser(request, "Ana");
        new LoginPage(page).logInAs(ana, TestApi.USER_PASSWORD);

        EventPage event = new EventPage(page).open(eventId);

        // with an array, hasText checks every option, in this order, and that there are no others
        assertThat(event.quantityOptions()).hasText(new String[] {"1", "2", "3", "4", "5", "6", "7", "8", "9", "10"});
        assertThat(event.quantitySelect()).hasValue("1");

        // the upper boundary works end to end: 10 tickets, 10 x 150 lei
        event.quantitySelect().selectOption("10");
        event.reserveTicketsButton().click();
        ReservationPage reservation = new ReservationPage(page);
        assertThat(reservation.lines().first()).containsText("10 × Gazon");
        assertThat(reservation.total()).hasText("Total: 1.500,00 lei");
    }
}
