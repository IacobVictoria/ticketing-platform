package ro.ticketing.e2e;

import com.microsoft.playwright.Page;
import com.microsoft.playwright.junit.UsePlaywright;
import org.junit.jupiter.api.Test;
import ro.ticketing.e2e.pages.Header;
import ro.ticketing.e2e.pages.LoginPage;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

/**
 * The access token lives only in Angular's memory, so a page reload loses it.
 * These tests check that the refresh-token cookie brings the session back (and that logout really ends it).
 */
@UsePlaywright(AppOptions.class)
class SessionTests {

    @Test
    void sessionSurvivesAPageReload(Page page) {
        new LoginPage(page).logInAs(TestApi.ADMIN_EMAIL, TestApi.ADMIN_PASSWORD);

        page.reload();

        // provideAppInitializer called /api/auth/refresh with the HttpOnly cookie before showing the page
        assertThat(Header.of(page).userName("Admin")).isVisible();
        assertThat(Header.of(page).logoutButton()).isVisible();
    }

    @Test
    void logoutEndsTheSession(Page page) {
        new LoginPage(page).logInAs(TestApi.ADMIN_EMAIL, TestApi.ADMIN_PASSWORD);
        Header header = Header.of(page);

        header.logoutButton().click();
        assertThat(header.loginLink()).isVisible();

        // after a reload we must still be logged out: the refresh token was revoked
        page.reload();
        assertThat(header.loginLink()).isVisible();
        assertThat(header.logoutButton()).isHidden();
    }
}
