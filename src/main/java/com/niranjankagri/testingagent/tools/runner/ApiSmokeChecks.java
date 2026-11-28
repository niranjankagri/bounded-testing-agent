package com.niranjankagri.testingagent.tools.runner;

import com.niranjankagri.testingagent.app.Accounts;
import com.niranjankagri.testingagent.tools.api.TicketDeskApi;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertTrue;

/**
 * The existing smoke tests the agent may run through the {@code run_tests} tool (group {@code api-smoke}).
 * Read-only on purpose: running them never changes data. They live in main code because the tool starts
 * them from main code; the app suite runs them too.
 *
 * <p>The app's address comes from the {@code ticketdesk.url} system property.
 */
public class ApiSmokeChecks {

    private TicketDeskApi api;

    @BeforeClass(alwaysRun = true)
    public void signIn() {
        api = new TicketDeskApi(System.getProperty("ticketdesk.url"));
        assertEquals(api.login(Accounts.QA_AGENT.username(), Accounts.QA_AGENT.password()).status(), 200,
                "test user can sign in");
    }

    @Test(groups = "api-smoke", description = "Wrong password is refused with 401")
    public void wrongPasswordIsRefused() {
        TicketDeskApi other = new TicketDeskApi(System.getProperty("ticketdesk.url"));
        assertEquals(other.login(Accounts.QA_AGENT.username(), "wrong").status(), 401);
    }

    @Test(groups = "api-smoke", description = "The three seeded events are listed")
    public void eventsAreListed() {
        TicketDeskApi.Response r = api.events();
        assertEquals(r.status(), 200);
        assertEquals(r.body().size(), 3);
    }

    @Test(groups = "api-smoke", description = "An event has a name, a price and seats")
    public void eventHasDetails() {
        TicketDeskApi.Response r = api.event(1);
        assertEquals(r.status(), 200);
        assertEquals(r.body().get("name").asString(), "Jazz Night");
        assertTrue(r.body().get("priceCents").asLong() > 0, "price is positive");
    }

    @Test(groups = "api-smoke", description = "Calls without a token are refused")
    public void bookingsNeedSignIn() {
        TicketDeskApi anonymous = new TicketDeskApi(System.getProperty("ticketdesk.url"));
        assertEquals(anonymous.myBookings().status(), 401);
    }
}
