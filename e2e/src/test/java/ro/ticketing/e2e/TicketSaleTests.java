package ro.ticketing.e2e;

import com.microsoft.playwright.APIRequestContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.junit.UsePlaywright;
import com.microsoft.playwright.options.AriaRole;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

/**
 * TKT-142, AC1: when the ticket section of an event page shows up, and what it shows.
 * A visitor (not logged in) is enough: the map is public.
 */
@UsePlaywright(AppOptions.class)
class TicketSaleTests {

    /** TC-2a: before salesStartAt there is a message with the start time instead of the map. */
    @Test
    void beforeTheSaleStartsTheMapIsReplacedByTheStartTime(Page page, APIRequestContext request) {
        String name = "Vanzare viitoare E2E " + System.nanoTime();
        String eventId = TestApi.createEvent(request, name, true, Instant.now().plus(2, ChronoUnit.DAYS), 250);

        page.navigate("/events/" + eventId);

        // wait for the page itself first, so the "is hidden" checks below are not made on a page still loading
        assertThat(page.getByRole(AriaRole.HEADING, new Page.GetByRoleOptions().setName(name))).isVisible();
        assertThat(page.getByText("Vânzarea biletelor începe")).isVisible();
        // no ticket section at all, so no seat can be picked
        assertThat(page.getByRole(AriaRole.HEADING, new Page.GetByRoleOptions().setName("Bilete"))).isHidden();
    }

    /** TC-2b + AC1: after salesStartAt the ticket section appears, with only the sectors that have a price. */
    @Test
    void afterTheSaleStartsOnlySectorsWithAPriceAreOnSale(Page page, APIRequestContext request) {
        String name = "Fara pret la tribuna E2E " + System.nanoTime();
        // Gazon has a price (150), Tribuna 1 has none
        String eventId = TestApi.createEvent(request, name, true, Instant.now(), null);

        page.navigate("/events/" + eventId);

        assertThat(page.getByRole(AriaRole.HEADING, new Page.GetByRoleOptions().setName("Bilete"))).isVisible();
        assertThat(page.getByRole(AriaRole.HEADING, new Page.GetByRoleOptions().setName("Gazon – 150,00 lei / bilet")))
                .isVisible();
        // the sector exists in the venue table above, but it is not for sale: no heading for it in "Bilete"
        assertThat(page.getByRole(AriaRole.HEADING,
                new Page.GetByRoleOptions().setName("Tribuna 1").setExact(false).setLevel(3))).hasCount(0);
        assertThat(page.getByText("Vânzarea biletelor începe")).isHidden();
    }
}
