package ro.ticketing.e2e.pages;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;

import java.util.regex.Pattern;

/** Page Object for /events/{id}: the event details and, once the sale started, the "Bilete" section. */
public class EventPage {

    private final Page page;
    /** Everything inside <main>, so the header's "Intră în cont" link is never mixed up with the one here. */
    private final Locator main;

    public EventPage(Page page) {
        this.page = page;
        this.main = page.getByRole(AriaRole.MAIN);
    }

    public EventPage open(String eventId) {
        page.navigate("/events/" + eventId);
        return this;
    }

    // ---- the event itself ----

    public Locator title(String eventName) {
        return main.getByRole(AriaRole.HEADING, new Locator.GetByRoleOptions().setName(eventName));
    }

    public Locator salesStartMessage() {
        return main.getByText("Vânzarea biletelor începe");
    }

    /** One row of the venue's sector table, e.g. "Gazon". */
    public Locator sectorRow(String sectorName) {
        return main.getByRole(AriaRole.ROW, new Locator.GetByRoleOptions().setName(sectorName));
    }

    // ---- the ticket section ----

    public Locator ticketsHeading() {
        return main.getByRole(AriaRole.HEADING, new Locator.GetByRoleOptions().setName("Bilete"));
    }

    /** The heading of a sector on sale, e.g. "Gazon – 150,00 lei / bilet". */
    public Locator sectorOnSale(String heading) {
        return main.getByRole(AriaRole.HEADING, new Locator.GetByRoleOptions().setName(heading));
    }

    /** "Intră în cont ca să rezervi bilete": shown in the ticket section to a visitor. */
    public Locator loginToReserveLink() {
        return main.getByRole(AriaRole.LINK, new Locator.GetByRoleOptions().setName("Intră în cont"));
    }

    /**
     * A seat button on the map. Its accessible name is "Rândul A, locul 7", or "Rândul A, locul 7, ocupat"
     * when someone holds it; the pattern matches both, and the "$" stops "locul 1" from matching "locul 10".
     */
    public Locator seat(String row, int number) {
        Pattern name = Pattern.compile("^Rândul " + row + ", locul " + number + "(, ocupat)?$");
        return main.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName(name));
    }

    public EventPage pickSeats(String row, int... numbers) {
        for (int number : numbers) {
            seat(row, number).click();
        }
        return this;
    }

    /** The bar under the map: "3 locuri alese, total 750,00 lei". */
    public Locator selectionSummary() {
        return main.getByText(Pattern.compile("(loc ales|locuri alese), total"));
    }

    public Locator reserveSeatsButton() {
        return main.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Rezervă locurile"));
    }

    /** The "Câte bilete?" dropdown of a standing sector: choose with selectOption("3"), not fill(). */
    public Locator quantitySelect() {
        return main.getByLabel("Câte bilete?");
    }

    /** The choices of that dropdown, e.g. "1", "2", ..., "10". */
    public Locator quantityOptions() {
        return quantitySelect().getByRole(AriaRole.OPTION);
    }

    public Locator reserveTicketsButton() {
        return main.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Rezervă biletele"));
    }

    /** The error message of the ticket section, e.g. after a 409 from booking. */
    public Locator error() {
        return main.getByRole(AriaRole.ALERT);
    }

    /** "Renunță" under the map: empties the selection (it does not cancel any reservation). */
    public Locator clearSelectionButton() {
        return main.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Renunță").setExact(true));
    }

    /** The seats picked right now: the map gives their buttons aria-pressed="true". */
    public Locator pickedSeats() {
        return main.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setPressed(true));
    }
}
