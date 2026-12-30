package ro.ticketing.e2e.pages;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;

/** Page Object for /reservations/{id}: the held tickets, the total, the countdown, the cancel button. */
public class ReservationPage {

    private final Locator main;

    public ReservationPage(Page page) {
        this.main = page.getByRole(AriaRole.MAIN);
    }

    public Locator heading() {
        return main.getByRole(AriaRole.HEADING, new Locator.GetByRoleOptions().setName("Rezervarea ta"));
    }

    /** One list item per seat (or per standing sector), e.g. "Tribuna 1, rândul A, locul 3   250,00 lei". */
    public Locator lines() {
        return main.getByRole(AriaRole.LISTITEM);
    }

    public Locator total() {
        return main.getByText("Total:");
    }

    /** The countdown, e.g. "09:58" (role="timer"). */
    public Locator timer() {
        return main.getByRole(AriaRole.TIMER);
    }

    public Locator cancelButton() {
        return main.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Renunță la rezervare"));
    }

    public Locator expiredMessage() {
        return main.getByText("Timpul a expirat");
    }

    public Locator cancelledMessage() {
        return main.getByText("Ai renunțat la această rezervare.");
    }
}
