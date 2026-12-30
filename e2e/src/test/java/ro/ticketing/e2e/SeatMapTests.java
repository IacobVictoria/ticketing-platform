package ro.ticketing.e2e;

import com.microsoft.playwright.APIRequestContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.junit.UsePlaywright;
import org.junit.jupiter.api.Test;
import ro.ticketing.e2e.pages.EventPage;
import ro.ticketing.e2e.pages.Header;
import ro.ticketing.e2e.pages.LoginPage;

import java.util.List;
import java.util.regex.Pattern;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

/**
 * TKT-142: the seat map before reserving (Ziua 3). Every test makes its own event and users,
 * so the tests can run in any order (or in parallel) without seeing each other's seats.
 * Booking must run with the queue off (app.queue.enabled=false), otherwise reservations get 403.
 */
@UsePlaywright(AppOptions.class)
class SeatMapTests {

    /** TC-12: a visitor sees the map but cannot reserve; the login link brings them back to the same event. */
    @Test
    void aVisitorSeesTheMapButMustLogInToReserve(Page page, APIRequestContext request) {
        String eventId = TestApi.createEvent(request, "Vizitator E2E " + System.nanoTime(), true);
        String ana = TestApi.verifiedUser(request, "Ana");

        EventPage event = new EventPage(page).open(eventId);
        event.pickSeats("A", 1);

        // the seat can be picked, but the reserve button stays disabled for a visitor
        assertThat(event.selectionSummary()).hasText("1 loc ales, total 250,00 lei");
        assertThat(event.reserveSeatsButton()).isDisabled();

        event.loginToReserveLink().click();
        assertThat(page).hasURL(Pattern.compile("/login\\?returnUrl="));
        new LoginPage(page).submit(ana, TestApi.USER_PASSWORD);

        // back on the same event, logged in: the link is gone
        assertThat(page).hasURL("http://localhost:4200/events/" + eventId);
        assertThat(Header.of(page).userName("Ana")).isVisible();
        assertThat(event.ticketsHeading()).isVisible();
        assertThat(event.loginToReserveLink()).hasCount(0);
    }

    /** TC-6 (UI): a seat someone else holds is shown as taken and cannot be picked. */
    @Test
    void aSeatHeldBySomeoneElseCannotBePicked(Page page, APIRequestContext request) {
        String eventId = TestApi.createEvent(request, "Loc ocupat E2E " + System.nanoTime(), true);
        // Arrange through the API: Bogdan already holds seat A1
        String bogdan = TestApi.verifiedUser(request, "Bogdan");
        String bogdansToken = TestApi.accessToken(request, bogdan, TestApi.USER_PASSWORD);
        TestApi.reserveSeats(request, bogdansToken, eventId, List.of(TestApi.seatId(request, eventId, "A", 1)));

        EventPage event = new EventPage(page).open(eventId);

        // the name screen readers hear says "ocupat", and the button is disabled
        assertThat(event.seat("A", 1)).hasAccessibleName("Rândul A, locul 1, ocupat");
        assertThat(event.seat("A", 1)).isDisabled();
        // the seat next to it is still free (so we know the map is not simply all disabled)
        assertThat(event.seat("A", 2)).hasAccessibleName("Rândul A, locul 2");
        assertThat(event.seat("A", 2)).isEnabled();
    }

    /** "Renunță" empties the whole selection, and the seats stay free (nothing was reserved). */
    @Test
    void clearingTheSelectionUnpicksEverySeat(Page page, APIRequestContext request) {
        String eventId = TestApi.createEvent(request, "Renunta E2E " + System.nanoTime(), true);
        EventPage event = new EventPage(page).open(eventId);
        event.pickSeats("A", 1, 2);
        // guard assertion: check the starting point, so a pass below really means "Renunță" did it
        assertThat(event.pickedSeats()).hasCount(2);
        assertThat(event.selectionSummary()).hasText("2 locuri alese, total 500,00 lei");

        event.clearSelectionButton().click();

        assertThat(event.pickedSeats()).hasCount(0);
        assertThat(event.selectionSummary()).hasCount(0);
        assertThat(event.clearSelectionButton()).hasCount(0);
        // still free: "Renunță" only forgets the selection, it does not reserve or hold anything
        assertThat(event.seat("A", 1)).hasAccessibleName("Rândul A, locul 1");
        assertThat(event.seat("A", 1)).isEnabled();
    }

    /**
     * TC-5 (UI): at most 10 seats per reservation. After the 10th, the other free seats are disabled.
     * A visitor is enough: the limit is on the map, before any request (booking checks it again, see the API tests).
     */
    @Test
    void atMostTenSeatsCanBePicked(Page page, APIRequestContext request) {
        String eventId = TestApi.createEvent(request, "Zece locuri E2E " + System.nanoTime(), true);

        EventPage event = new EventPage(page).open(eventId);
        event.pickSeats("A", 1, 2, 3, 4, 5, 6, 7, 8, 9, 10);

        assertThat(event.selectionSummary()).containsText("10 locuri alese, total 2.500,00 lei");
        assertThat(page.getByText("Poți alege cel mult 10 locuri.")).isVisible();
        // boundary: the 11th cannot be added...
        assertThat(event.seat("A", 11)).isDisabled();
        // ...but a picked seat can still be removed, and then the 11th becomes available
        event.seat("A", 10).click();
        assertThat(event.selectionSummary()).containsText("9 locuri alese");
        assertThat(event.seat("A", 11)).isEnabled();

        // "Renunță" while the selection is full must reset the limit too (not only the list):
        // 10 other seats can be picked, and the limit still applies after that
        event.pickSeats("A", 10);
        event.clearSelectionButton().click();
        event.pickSeats("A", 11, 12, 13, 14, 15, 16, 17, 18, 19, 20);
        assertThat(event.selectionSummary()).containsText("10 locuri alese");
        assertThat(event.seat("A", 1)).isDisabled();
    }
}
