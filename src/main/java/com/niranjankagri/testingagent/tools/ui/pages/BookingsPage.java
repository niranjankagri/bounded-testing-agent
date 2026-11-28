package com.niranjankagri.testingagent.tools.ui.pages;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;

import java.util.ArrayList;
import java.util.List;

/** "My bookings": the signed-in user's bookings with a cancel button on active ones. */
public final class BookingsPage extends BasePage {

    /** One row as the customer sees it. */
    public record BookingRow(long id, String event, int seats, String status) {
    }

    public BookingsPage(Page page, String baseUrl) {
        super(page, baseUrl);
    }

    public BookingsPage open() {
        page.navigate(baseUrl + "/bookings");
        byTestId("bookings").waitFor();
        return this;
    }

    public List<BookingRow> rows() {
        List<BookingRow> rows = new ArrayList<>();
        Locator trs = page.locator("[data-testid=bookings] tbody tr");
        for (int i = 0; i < trs.count(); i++) {
            Locator tr = trs.nth(i);
            long id = Long.parseLong(tr.getAttribute("data-testid").substring("booking-".length()));
            rows.add(new BookingRow(id,
                    tr.getByTestId("event").textContent().strip(),
                    Integer.parseInt(tr.getByTestId("seats").textContent().strip()),
                    tr.getByTestId("status").textContent().strip()));
        }
        return rows;
    }

    /** Cancels one booking and stays on this page. */
    public BookingsPage cancel(long bookingId) {
        page.getByTestId("booking-" + bookingId).getByTestId("cancel").click();
        page.getByTestId("booking-" + bookingId).getByTestId("status").filter(
                new Locator.FilterOptions().setHasText("CANCELLED")).waitFor();
        return this;
    }

    public HeaderComponent header() {
        return new HeaderComponent(page, baseUrl);
    }
}
