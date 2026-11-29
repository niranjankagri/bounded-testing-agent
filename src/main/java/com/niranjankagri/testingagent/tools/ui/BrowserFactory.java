package com.niranjankagri.testingagent.tools.ui;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;

import java.util.Locale;
import java.util.Map;

/**
 * Creates the browser for the UI tests and the UI tool, in one place. Headless by default; the browser
 * comes from the {@code browser} system property (chromium, firefox or webkit), {@code headed=true}
 * shows the window.
 */
public final class BrowserFactory {

    private BrowserFactory() {
    }

    /**
     * Never install browsers at run time. Playwright's default downloads every missing browser on
     * {@code create()} and prints its progress on stdout, which inside the MCP tool server is the protocol
     * channel. Browsers come from the install step instead; a missing one fails the launch with a clear message.
     */
    static final Map<String, String> ENV = Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1");

    /** A Playwright instance that never downloads browsers. One per thread; the caller closes it. */
    public static Playwright playwright() {
        return Playwright.create(new Playwright.CreateOptions().setEnv(ENV));
    }

    /**
     * Launches a browser. The caller owns both and closes the browser before the Playwright instance.
     *
     * @param playwright the Playwright instance (one per thread)
     */
    public static Browser launch(Playwright playwright) {
        String name = System.getProperty("browser", "chromium").toLowerCase(Locale.ROOT);
        BrowserType type = switch (name) {
            case "firefox" -> playwright.firefox();
            case "webkit" -> playwright.webkit();
            default -> playwright.chromium();
        };
        return type.launch(new BrowserType.LaunchOptions()
                .setHeadless(!Boolean.getBoolean("headed")));
    }
}
