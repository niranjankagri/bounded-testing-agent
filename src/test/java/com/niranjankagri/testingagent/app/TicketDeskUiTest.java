package com.niranjankagri.testingagent.app;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.niranjankagri.testingagent.tools.ui.BrowserFactory;
import com.niranjankagri.testingagent.tools.ui.pages.BookingsPage;
import com.niranjankagri.testingagent.tools.ui.pages.EventPage;
import com.niranjankagri.testingagent.tools.ui.pages.EventsPage;
import com.niranjankagri.testingagent.tools.ui.pages.LoginPage;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.nio.file.Path;
import java.util.EnumSet;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertTrue;

/**
 * Ticket Desk in the browser, through the page objects (the same ones the agent's UI tool uses). Hardened
 * build, plus the one UI-visible defect (STALE_PRICE) checked on its own app.
 */
public class TicketDeskUiTest {

    private Playwright playwright;
    private Browser browser;
    private TicketDeskApp app;
    private BrowserContext context;
    private Page page;

    @BeforeClass
    public void launch() {
        playwright = BrowserFactory.playwright();
        browser = BrowserFactory.launch(playwright);
    }

    @BeforeMethod
    public void freshAppAndPage() {
        app = TicketDeskApp.start(0, Path.of("target", "test-apps", "ui.db"), EnumSet.noneOf(Defect.class));
        context = browser.newContext();
        page = context.newPage();
    }

    @AfterMethod(alwaysRun = true)
    public void close() {
        context.close();
        app.close();
    }

    @AfterClass(alwaysRun = true)
    public void quit() {
        browser.close();
        playwright.close();
    }

    private EventsPage signIn(String baseUrl) {
        return new LoginPage(page, baseUrl).open()
                .signIn(Accounts.QA_AGENT.username(), Accounts.QA_AGENT.password());
    }

    @Test(description = "R1: wrong password shows an error, right one opens the events page")
    public void signIn() {
        LoginPage login = new LoginPage(page, app.baseUrl()).open()
                .signInExpectingError(Accounts.QA_AGENT.username(), "wrong");
        assertEquals(login.error(), "Wrong user name or password");
        assertEquals(signIn(app.baseUrl()).header().signedInAs(), Accounts.QA_AGENT.displayName());
    }

    @Test(description = "R4: the events page shows the current price (€52.00 after the change)")
    public void eventsPageShowsCurrentPrice() {
        EventsPage.EventRow jazz = signIn(app.baseUrl()).rows().get(0);
        assertEquals(jazz.name(), "Jazz Night");
        assertEquals(jazz.price(), "€52.00");
    }

    @Test(description = "Book on the event page, see it in My bookings, cancel it, seats come back")
    public void bookAndCancel() {
        EventPage event = signIn(app.baseUrl()).openEvent(2);
        assertEquals(event.seatsLeft(), 60);
        BookingsPage bookings = event.book(2);
        BookingsPage.BookingRow row = bookings.rows().get(0);
        assertEquals(row.event(), "Comedy Club");
        assertEquals(row.status(), "ACTIVE");
        bookings.cancel(row.id());
        assertEquals(bookings.rows().get(0).status(), "CANCELLED");
        assertEquals(bookings.header().openEvents().rows().get(1).seatsLeft(), 60);
    }

    @Test(description = "R2 in the browser: 5 seats with 3 left is refused with a message")
    public void overbookingRefusedInTheBrowser() {
        String message = signIn(app.baseUrl()).openEvent(3).bookExpectingRefusal(5);
        assertEquals(message, "Only 3 seats left");
    }

    @Test(description = "R6: the slow Chamber Concert page still loads within 3 s (the decoy)")
    public void slowPageIsWithinTheLimit() {
        signIn(app.baseUrl());
        long start = System.nanoTime();
        new EventPage(page, app.baseUrl()).open(TicketDeskApp.SLOW_EVENT);
        long millis = (System.nanoTime() - start) / 1_000_000;
        assertTrue(millis >= TicketDeskApp.SLOW_PAGE_MILLIS && millis < 3000, "took " + millis + " ms");
    }

    @Test(description = "Seeded defect STALE_PRICE: the events page keeps showing €45.00")
    public void stalePriceDefect() {
        try (TicketDeskApp broken = TicketDeskApp.start(0, Path.of("target", "test-apps", "ui-stale.db"),
                EnumSet.of(Defect.STALE_PRICE))) {
            assertEquals(signIn(broken.baseUrl()).rows().get(0).price(), "€45.00");
        }
    }
}
