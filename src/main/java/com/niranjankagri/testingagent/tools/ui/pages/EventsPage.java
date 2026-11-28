package com.niranjankagri.testingagent.tools.ui.pages;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;

import java.util.ArrayList;
import java.util.List;

/** The events list: name, venue, price and seats left per event. */
public final class EventsPage extends BasePage {

    /** One row as the customer sees it. */
    public record EventRow(long id, String name, String price, int seatsLeft) {
    }

    public EventsPage(Page page, String baseUrl) {
        super(page, baseUrl);
    }

    /** Opens {@code /events} (needs a signed-in session). */
    public EventsPage open() {
        page.navigate(baseUrl + "/events");
        byTestId("events").waitFor();
        return this;
    }

    public HeaderComponent header() {
        return new HeaderComponent(page, baseUrl);
    }

    /** Every row of the table, in page order. */
    public List<EventRow> rows() {
        List<EventRow> rows = new ArrayList<>();
        Locator trs = page.locator("[data-testid=events] tbody tr");
        for (int i = 0; i < trs.count(); i++) {
            Locator tr = trs.nth(i);
            long id = Long.parseLong(tr.getAttribute("data-testid").substring("event-".length()));
            rows.add(new EventRow(id,
                    tr.getByTestId("event-link").textContent().strip(),
                    tr.getByTestId("price").textContent().strip(),
                    Integer.parseInt(tr.getByTestId("seats-left").textContent().strip())));
        }
        return rows;
    }

    /** Opens one event's page from the list. */
    public EventPage openEvent(long id) {
        page.getByTestId("event-" + id).getByTestId("event-link").click();
        return new EventPage(page, baseUrl).waitUntilLoaded();
    }
}
