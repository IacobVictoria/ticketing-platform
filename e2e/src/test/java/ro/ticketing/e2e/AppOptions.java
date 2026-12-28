package ro.ticketing.e2e;

import com.microsoft.playwright.APIRequest;
import com.microsoft.playwright.junit.Options;
import com.microsoft.playwright.junit.OptionsFactory;

import java.nio.file.Paths;

/** Settings shared by every test class: where the app is, whether we see the browser window, traces. */
public class AppOptions implements OptionsFactory {

    /** Angular dev server; its proxy sends /api to platform (8081) and booking (8082). */
    static final String BASE_URL = "http://localhost:4200";

    @Override
    public Options getOptions() {
        return new Options()
                .setBaseUrl(BASE_URL)
                // the APIRequestContext fixture (used by TestApi) does NOT take baseUrl from above: it needs its own,
                // otherwise request.post("/api/...") fails with "Invalid URL"
                .setApiRequestOptions(new APIRequest.NewContextOptions().setBaseURL(BASE_URL))
                // mvnw test -Dheaded  -> opens a real Chrome window, useful while writing a test
                .setHeadless(System.getProperty("headed") == null)
                // a trace (.zip) is kept only for failed tests; mvnw test -Dtrace keeps one for every test
                .setTrace(System.getProperty("trace") == null ? Options.Trace.RETAIN_ON_FAILURE : Options.Trace.ON)
                .setOutputDir(Paths.get("target", "playwright"));
    }
}
