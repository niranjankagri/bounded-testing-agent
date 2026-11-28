package com.niranjankagri.testingagent.tools.ui.pages;

import com.microsoft.playwright.Page;

/** The header shown on every signed-in page: navigation, the signed-in user, sign out. */
public final class HeaderComponent {

    private final Page page;
    private final String baseUrl;

    HeaderComponent(Page page, String baseUrl) {
        this.page = page;
        this.baseUrl = baseUrl;
    }

    /** Display name of the signed-in user. */
    public String signedInAs() {
        return page.getByTestId("user").textContent().strip();
    }

    public EventsPage openEvents() {
        page.getByTestId("nav-events").click();
        return new EventsPage(page, baseUrl);
    }

    public BookingsPage openBookings() {
        page.getByTestId("nav-bookings").click();
        return new BookingsPage(page, baseUrl);
    }

    public LoginPage signOut() {
        page.getByTestId("sign-out").click();
        return new LoginPage(page, baseUrl);
    }
}
