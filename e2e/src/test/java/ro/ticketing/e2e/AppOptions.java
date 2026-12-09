package ro.ticketing.e2e;

import com.microsoft.playwright.junit.Options;
import com.microsoft.playwright.junit.OptionsFactory;

import java.nio.file.Paths;

/** Settings shared by every test class: where the app is, whether we see the browser window, traces. */
public class AppOptions implements OptionsFactory {

    @Override
    public Options getOptions() {
        return new Options()
                .setBaseUrl("http://localhost:4200")
                // mvnw test -Dheaded  -> opens a real Chrome window, useful while writing a test
                .setHeadless(System.getProperty("headed") == null)
                // a trace (.zip) is kept only for failed tests; mvnw test -Dtrace keeps one for every test
                .setTrace(System.getProperty("trace") == null ? Options.Trace.RETAIN_ON_FAILURE : Options.Trace.ON)
                .setOutputDir(Paths.get("target", "playwright"));
    }
}
