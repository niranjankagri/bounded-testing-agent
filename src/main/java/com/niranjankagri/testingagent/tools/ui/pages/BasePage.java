package com.niranjankagri.testingagent.tools.ui.pages;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;

import java.nio.file.Path;

/**
 * What every Ticket Desk page object shares: the Playwright page, the base URL, and locating elements by
 * their {@code data-testid}. Locators stay private to the page objects; tests and tools call methods.
 */
public abstract class BasePage {

    protected final Page page;
    protected final String baseUrl;

    protected BasePage(Page page, String baseUrl) {
        this.page = page;
        this.baseUrl = baseUrl;
    }

    /** Element with this {@code data-testid}. */
    protected Locator byTestId(String id) {
        return page.getByTestId(id);
    }

    /** Saves a full-page screenshot as evidence and returns where. */
    public Path screenshot(Path file) {
        page.screenshot(new Page.ScreenshotOptions().setPath(file).setFullPage(true));
        return file;
    }

    /** Current page title. */
    public String title() {
        return page.title();
    }
}
