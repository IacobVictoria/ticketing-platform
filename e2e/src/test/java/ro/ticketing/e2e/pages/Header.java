package ro.ticketing.e2e.pages;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;

/** The bar at the top of every page (the "Cont" navigation): who is logged in, log in / log out. */
public class Header {

    private final Locator nav;

    private Header(Page page) {
        this.nav = page.getByRole(AriaRole.NAVIGATION, new Page.GetByRoleOptions().setName("Cont"));
    }

    public static Header of(Page page) {
        return new Header(page);
    }

    /** The first name of the logged-in user, e.g. "Admin". */
    public Locator userName(String firstName) {
        return nav.getByText(firstName, new Locator.GetByTextOptions().setExact(true));
    }

    public Locator logoutButton() {
        return nav.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Ieși din cont"));
    }

    public Locator loginLink() {
        return nav.getByRole(AriaRole.LINK, new Locator.GetByRoleOptions().setName("Intră în cont"));
    }
}
