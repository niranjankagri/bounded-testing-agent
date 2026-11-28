package com.niranjankagri.testingagent.tools.ui;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;

import java.util.Locale;

/**
 * Creates the browser for the UI tests and the UI tool, in one place. Headless by default; the browser
 * comes from the {@code browser} system property (chromium, firefox or webkit), {@code headed=true}
 * shows the window.
 */
public final class BrowserFactory {

    private BrowserFactory() {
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
