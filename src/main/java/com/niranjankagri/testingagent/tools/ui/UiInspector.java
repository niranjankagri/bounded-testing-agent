package com.niranjankagri.testingagent.tools.ui;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.niranjankagri.testingagent.app.Accounts;
import com.niranjankagri.testingagent.tools.ui.pages.EventPage;
import com.niranjankagri.testingagent.tools.ui.pages.EventsPage;
import com.niranjankagri.testingagent.tools.ui.pages.LoginPage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * The UI tool: what a customer sees, read through the page objects, with a screenshot as evidence. Each
 * call starts a fresh browser and signs in as the test user, so calls never share state.
 */
public final class UiInspector {

    /** The events list as shown, plus the screenshot. */
    public record EventsView(List<EventsPage.EventRow> rows, Path screenshot) {
    }

    /** One event page as shown, how long it took to load, plus the screenshot. */
    public record EventView(long id, String name, String price, int seatsLeft, long loadMillis, Path screenshot) {
    }

    private final String baseUrl;
    private final Path evidenceDir;

    /**
     * @param baseUrl     the app
     * @param evidenceDir where screenshots go (created)
     */
    public UiInspector(String baseUrl, Path evidenceDir) {
        this.baseUrl = baseUrl;
        this.evidenceDir = evidenceDir;
    }

    /** Signs in and reads the events page. */
    public EventsView events(String screenshotName) {
        try (Playwright pw = BrowserFactory.playwright(); Browser browser = BrowserFactory.launch(pw);
             BrowserContext context = browser.newContext()) {
            Page page = context.newPage();
            EventsPage events = new LoginPage(page, baseUrl).open()
                    .signIn(Accounts.QA_AGENT.username(), Accounts.QA_AGENT.password());
            List<EventsPage.EventRow> rows = events.rows();
            return new EventsView(rows, events.screenshot(file(screenshotName)));
        }
    }

    /** Signs in, opens one event page and times the navigation (request to rendered heading). */
    public EventView event(long id, String screenshotName) {
        try (Playwright pw = BrowserFactory.playwright(); Browser browser = BrowserFactory.launch(pw);
             BrowserContext context = browser.newContext()) {
            Page page = context.newPage();
            new LoginPage(page, baseUrl).open()
                    .signIn(Accounts.QA_AGENT.username(), Accounts.QA_AGENT.password());
            long start = System.nanoTime();
            EventPage event = new EventPage(page, baseUrl).open(id);
            long millis = (System.nanoTime() - start) / 1_000_000;
            return new EventView(id, event.name(), event.price(), event.seatsLeft(), millis,
                    event.screenshot(file(screenshotName)));
        }
    }

    private Path file(String name) {
        try {
            Files.createDirectories(evidenceDir);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        return evidenceDir.resolve(name + ".png");
    }
}
