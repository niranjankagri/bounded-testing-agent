package com.niranjankagri.testingagent.app;

import com.niranjankagri.testingagent.tools.api.TicketDeskApi;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.nio.file.Path;
import java.util.EnumSet;
import java.util.Set;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertTrue;

/**
 * Ticket Desk's API rules on the hardened build, and that each API-visible seeded defect really breaks
 * its rule when switched on. The agent is only judged against these defects, so they must be real.
 */
public class TicketDeskApiTest {

    private TicketDeskApp app;

    @BeforeMethod
    public void freshApp() {
        app = start(EnumSet.noneOf(Defect.class));
    }

    @AfterMethod(alwaysRun = true)
    public void stop() {
        app.close();
    }

    private static TicketDeskApp start(Set<Defect> defects) {
        return TicketDeskApp.start(0, Path.of("target", "test-apps", "api-" + defects.hashCode() + ".db"), defects);
    }

    private TicketDeskApi signedIn(TicketDeskApp target, Accounts account) {
        TicketDeskApi api = new TicketDeskApi(target.baseUrl());
        assertEquals(api.login(account.username(), account.password()).status(), 200);
        return api;
    }

    @Test(description = "R1: wrong password is refused, right one gives a token")
    public void signIn() {
        TicketDeskApi api = new TicketDeskApi(app.baseUrl());
        assertEquals(api.login(Accounts.QA_AGENT.username(), "nope").status(), 401);
        assertEquals(api.login(Accounts.QA_AGENT.username(), Accounts.QA_AGENT.password()).status(), 200);
    }

    @Test(description = "R2: booking more seats than are left is refused and changes nothing")
    public void overbookingIsRefused() {
        TicketDeskApi api = signedIn(app, Accounts.QA_AGENT);
        TicketDeskApi.Response r = api.book(3, 5);
        assertEquals(r.status(), 409, r.body().toString());
        assertEquals(api.event(3).body().get("seatsLeft").asInt(), 3);
    }

    @Test(description = "R2: more than 6 seats at once is refused")
    public void sevenSeatsAreRefused() {
        assertEquals(signedIn(app, Accounts.QA_AGENT).book(2, 7).status(), 400);
    }

    @Test(description = "R3: cancelling gives the seats back")
    public void cancelReturnsSeats() {
        TicketDeskApi api = signedIn(app, Accounts.QA_AGENT);
        long id = api.book(2, 4).body().get("id").asLong();
        assertEquals(api.event(2).body().get("seatsLeft").asInt(), 56);
        assertEquals(api.cancel(id).status(), 200);
        assertEquals(api.event(2).body().get("seatsLeft").asInt(), 60);
    }

    @Test(description = "R4: the API returns the current price after the box-office change")
    public void apiShowsCurrentPrice() {
        assertEquals(signedIn(app, Accounts.QA_AGENT).event(TicketDeskApp.PRICE_CHANGED_EVENT)
                .body().get("priceCents").asLong(), TicketDeskApp.NEW_PRICE_CENTS);
    }

    @Test(description = "R5: another customer's booking does not exist for the test user")
    public void othersBookingIsHidden() {
        assertEquals(signedIn(app, Accounts.QA_AGENT).booking(1).status(), 404);
        assertEquals(signedIn(app, Accounts.ALICE).booking(1).status(), 200);
    }

    @Test(description = "Seeded defect OVERBOOKING: 5 seats with 3 left is accepted and seats go negative")
    public void overbookingDefect() {
        try (TicketDeskApp broken = start(EnumSet.of(Defect.OVERBOOKING))) {
            TicketDeskApi api = signedIn(broken, Accounts.QA_AGENT);
            assertEquals(api.book(3, 5).status(), 201);
            assertEquals(api.event(3).body().get("seatsLeft").asInt(), -2);
        }
    }

    @Test(description = "Seeded defect CANCEL_KEEPS_SEATS: seats stay taken after cancelling")
    public void cancelDefect() {
        try (TicketDeskApp broken = start(EnumSet.of(Defect.CANCEL_KEEPS_SEATS))) {
            TicketDeskApi api = signedIn(broken, Accounts.QA_AGENT);
            long id = api.book(2, 4).body().get("id").asLong();
            api.cancel(id);
            assertEquals(api.event(2).body().get("seatsLeft").asInt(), 56);
            assertEquals(api.booking(id).body().get("status").asString(), "CANCELLED");
        }
    }

    @Test(description = "Seeded defect OTHERS_BOOKING_VISIBLE: the test user reads Alice's booking")
    public void idorDefect() {
        try (TicketDeskApp broken = start(EnumSet.of(Defect.OTHERS_BOOKING_VISIBLE))) {
            TicketDeskApi.Response r = signedIn(broken, Accounts.QA_AGENT).booking(1);
            assertEquals(r.status(), 200);
            assertEquals(r.body().get("username").asString(), "alice");
        }
    }

    @Test(description = "Defect list parsing: all, none, names")
    public void parseDefects() {
        assertEquals(Defect.parse("all"), EnumSet.allOf(Defect.class));
        assertTrue(Defect.parse("").isEmpty());
        assertEquals(Defect.parse("stale_price, overbooking"), EnumSet.of(Defect.STALE_PRICE, Defect.OVERBOOKING));
    }

    @Test
    public void freePortsAreOnesABrowserWillOpen() {
        // Windows hands out free ports from 1024 up, in sequence; 1719 once made a UI test fail with ERR_UNSAFE_PORT
        for (int i = 0; i < 30; i++) {
            assertTrue(TicketDeskApp.browserSafeFreePort() > TicketDeskApp.HIGHEST_BROWSER_BLOCKED_PORT);
        }
    }
}
