package ro.ticketing.e2e.pages;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;

/**
 * Page Object for /login: the locators of the page and what a user does there.
 * No assertions here: the test decides what it expects, the page only knows how to find and click things.
 */
public class LoginPage {

    private final Page page;

    public LoginPage(Page page) {
        this.page = page;
    }

    public LoginPage open() {
        page.navigate("/login");
        return this;
    }

    /** Fills the form and presses the button; does not wait for anything (the test checks what happened). */
    public void submit(String email, String password) {
        emailInput().fill(email);
        passwordInput().fill(password);
        submitButton().click();
    }

    /**
     * For tests where logging in is only the setup: opens the page, logs in and waits until it worked.
     * waitFor() is a wait, not an assertion: if login fails, the test stops here with a timeout.
     */
    public void logInAs(String email, String password) {
        open();
        submit(email, password);
        Header.of(page).logoutButton().waitFor();
    }

    public Locator emailInput() {
        return page.getByLabel("Email");
    }

    public Locator passwordInput() {
        return page.getByLabel("Parolă");
    }

    public Locator submitButton() {
        return page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Intră în cont"));
    }

    public Locator error() {
        return page.getByRole(AriaRole.ALERT);
    }
}
