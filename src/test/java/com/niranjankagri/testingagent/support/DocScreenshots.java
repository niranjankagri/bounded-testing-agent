package com.niranjankagri.testingagent.support;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.niranjankagri.testingagent.app.Accounts;
import com.niranjankagri.testingagent.app.Defect;
import com.niranjankagri.testingagent.app.TicketDeskApp;
import com.niranjankagri.testingagent.tools.ui.BrowserFactory;
import com.niranjankagri.testingagent.tools.ui.pages.EventsPage;
import com.niranjankagri.testingagent.tools.ui.pages.LoginPage;

import java.nio.file.Path;
import java.util.EnumSet;
import java.util.Set;

/**
 * Takes the README's app screenshots through the page objects:
 * {@code mvnw -q test-compile exec:java -Dexec.classpathScope=test -Dexec.mainClass=com.niranjankagri.testingagent.support.DocScreenshots}
 */
public final class DocScreenshots {

    private DocScreenshots() {
    }

    public static void main(String[] args) {
        Path out = Path.of("docs", "images");
        shoot(EnumSet.noneOf(Defect.class), out, "hardened");
        shoot(EnumSet.allOf(Defect.class), out, "defects");
        System.exit(0);
    }

    private static void shoot(Set<Defect> defects, Path out, String name) {
        try (TicketDeskApp app = TicketDeskApp.start(0, Path.of("target", "doc-shots", name + ".db"), defects);
             Playwright pw = BrowserFactory.playwright(); Browser browser = BrowserFactory.launch(pw);
             BrowserContext context = browser.newContext(new Browser.NewContextOptions().setViewportSize(900, 520))) {
            Page page = context.newPage();
            EventsPage events = new LoginPage(page, app.baseUrl()).open()
                    .signIn(Accounts.QA_AGENT.username(), Accounts.QA_AGENT.password());
            events.screenshot(out.resolve("events-" + name + ".png"));
            if (name.equals("hardened")) {
                events.openEvent(3).screenshot(out.resolve("event-page.png"));
            }
        }
    }
}
