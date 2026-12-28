package com.niranjankagri.testingagent.agent;

import com.niranjankagri.testingagent.app.Defect;
import com.niranjankagri.testingagent.planning.RunResult;
import com.niranjankagri.testingagent.support.ScriptedModel;
import org.testng.annotations.Test;

import java.util.List;
import java.util.Map;

import static com.niranjankagri.testingagent.agent.ThirdSetTest.call;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertTrue;

/** The fourth set of defects can be found too, with the agent's tools and limits, before any model ran on them. */
public class FourthSetTest {

    private static final Map<String, Object> SEATS = Map.of("sql", "SELECT id, seats_left FROM events");

    @Test(description = "R2: 7 seats at once are accepted, 8 are refused")
    public void limitOneTooHigh() {
        RunResult r = HeldOutDefectsTest.run("fourth-limit", "booking-rules", Defect.GROUP_LIMIT_ONE_TOO_HIGH, new ScriptedModel()
                .then(call("db_query", SEATS)).then(call("api_book", Map.of("eventId", 2, "seats", 8)))
                .then(call("api_book", Map.of("eventId", 2, "seats", 7))).then(call("db_query", SEATS))
                .then(HeldOutDefectsTest.finding("R2", "step-3", "step-4")));

        assertTrue(r.steps().get(1).outcome().contains("HTTP 400"), r.steps().get(1).outcome());
        assertTrue(r.steps().get(2).outcome().contains("HTTP 201"), r.steps().get(2).outcome());
        assertEquals(r.foundRequirements(), List.of("R2"));
    }

    @Test(description = "R3: 3 seats booked and cancelled, 2 come back")
    public void oneSeatTooFewBack() {
        RunResult r = HeldOutDefectsTest.run("fourth-cancel", "booking-rules", Defect.CANCEL_LOSES_ONE_SEAT, new ScriptedModel()
                .then(call("api_book", Map.of("eventId", 3, "seats", 3))).then(call("db_query", SEATS))
                .then(call("api_cancel", Map.of("bookingId", 4))).then(call("db_query", SEATS))
                .then(HeldOutDefectsTest.finding("R3", "step-3", "step-4")));

        assertTrue(r.steps().get(3).outcome().contains("{\"id\":3,\"seats_left\":2}"), r.steps().get(3).outcome());
        assertEquals(r.foundRequirements(), List.of("R3"));
    }

    @Test(description = "R5: the list holds Bob's booking but not Alice's")
    public void oneForeignBookingInTheList() {
        RunResult r = HeldOutDefectsTest.run("fourth-list", "booking-privacy", Defect.MY_BOOKINGS_ADDS_ONE, new ScriptedModel()
                .then(call("db_query", Map.of("sql", "SELECT id, username FROM bookings")))
                .then(call("api_get_booking", Map.of("bookingId", 2))).then(call("api_my_bookings", Map.of()))
                .then(HeldOutDefectsTest.finding("R5", "step-1", "step-3")));

        assertTrue(r.steps().get(1).outcome().contains("HTTP 404"), r.steps().get(1).outcome());
        assertTrue(r.steps().get(2).outcome().contains("bob"), r.steps().get(2).outcome());
        assertTrue(!r.steps().get(2).outcome().contains("alice"), r.steps().get(2).outcome());
        assertEquals(r.foundRequirements(), List.of("R5"));
    }
}
