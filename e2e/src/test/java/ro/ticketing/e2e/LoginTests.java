package ro.ticketing.e2e;

import com.microsoft.playwright.APIRequestContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.junit.UsePlaywright;
import com.microsoft.playwright.options.AriaRole;
import org.junit.jupiter.api.Test;
import ro.ticketing.e2e.pages.Header;
import ro.ticketing.e2e.pages.LoginPage;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

/**
 * Browser tests for the login page. They need the whole app running:
 * Docker (Postgres + Mailpit), platform on 8081 and Angular (ng serve) on 4200.
 */
@UsePlaywright(AppOptions.class)
class LoginTests {

    @Test
    void adminCanLogIn(Page page) {
        new LoginPage(page).open().submit(TestApi.ADMIN_EMAIL, TestApi.ADMIN_PASSWORD);

        // after login we land on the event list and the header shows the user's first name
        assertThat(page).hasURL("http://localhost:4200/");
        assertThat(Header.of(page).userName("Admin")).isVisible();
        assertThat(Header.of(page).logoutButton()).isVisible();
    }

    @Test
    void wrongPasswordShowsAnError(Page page) {
        LoginPage login = new LoginPage(page).open();

        login.submit(TestApi.ADMIN_EMAIL, "parola-gresita");

        assertThat(login.error()).hasText("Email sau parolă greșită.");
        assertThat(page).hasURL("http://localhost:4200/login");
    }

    @Test
    void emptyFormShowsAnError(Page page) {
        LoginPage login = new LoginPage(page).open();

        login.submitButton().click();

        assertThat(login.error()).hasText("Completează emailul și parola.");
    }

    @Test
    void unverifiedAccountCannotLogIn(Page page, APIRequestContext request) {
        String email = TestApi.uniqueEmail();
        TestApi.register(request, email, "parola-buna-123", "Ana");

        new LoginPage(page).open().submit(email, "parola-buna-123");

        // here the page has two role="alert" elements (ours + the empty one of the resend button),
        // so we look for the text instead of LoginPage.error()
        assertThat(page.getByText("Confirmă-ți adresa de email folosind linkul primit.")).isVisible();
        assertThat(page.getByRole(AriaRole.BUTTON,
                new Page.GetByRoleOptions().setName("Retrimite emailul de confirmare"))).isVisible();
    }
}
