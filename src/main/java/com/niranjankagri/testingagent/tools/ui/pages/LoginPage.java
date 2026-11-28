package com.niranjankagri.testingagent.tools.ui.pages;

import com.microsoft.playwright.Page;

/** The sign-in page. */
public final class LoginPage extends BasePage {

    public LoginPage(Page page, String baseUrl) {
        super(page, baseUrl);
    }

    /** Opens {@code /login}. */
    public LoginPage open() {
        page.navigate(baseUrl + "/login");
        return this;
    }

    /** Signs in with valid credentials and lands on the events page. */
    public EventsPage signIn(String username, String password) {
        fill(username, password);
        page.waitForURL("**/events");
        return new EventsPage(page, baseUrl);
    }

    /** Tries to sign in with wrong credentials and stays here. */
    public LoginPage signInExpectingError(String username, String password) {
        fill(username, password);
        byTestId("error").waitFor();
        return this;
    }

    public String error() {
        return byTestId("error").textContent().strip();
    }

    private void fill(String username, String password) {
        byTestId("username").fill(username);
        byTestId("password").fill(password);
        byTestId("sign-in").click();
    }
}
