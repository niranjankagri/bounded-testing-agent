package com.niranjankagri.testingagent.tools.ui.pages;

import com.microsoft.playwright.Page;

/** One event: details and the booking form. */
public final class EventPage extends BasePage {

    public EventPage(Page page, String baseUrl) {
        super(page, baseUrl);
    }

    /** Opens {@code /events/<id>} directly. */
    public EventPage open(long id) {
        page.navigate(baseUrl + "/events/" + id);
        return waitUntilLoaded();
    }

    EventPage waitUntilLoaded() {
        byTestId("event-name").waitFor();
        return this;
    }

    public String name() {
        return byTestId("event-name").textContent().strip();
    }

    public String price() {
        return byTestId("price").textContent().strip();
    }

    public int seatsLeft() {
        return Integer.parseInt(byTestId("seats-left").textContent().strip());
    }

    /** Books seats and lands on "My bookings". */
    public BookingsPage book(int seats) {
        byTestId("seats").fill(Integer.toString(seats));
        byTestId("book").click();
        page.waitForURL("**/bookings");
        return new BookingsPage(page, baseUrl);
    }

    /** Tries a booking the app refuses and returns its message. */
    public String bookExpectingRefusal(int seats) {
        byTestId("seats").fill(Integer.toString(seats));
        // The number input's own max would stop the browser from submitting; the server rule is under test
        page.evaluate("document.querySelector('[data-testid=seats]').removeAttribute('max')");
        byTestId("book").click();
        byTestId("message").waitFor();
        return byTestId("message").textContent().strip();
    }

    public HeaderComponent header() {
        return new HeaderComponent(page, baseUrl);
    }
}
