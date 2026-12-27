package com.niranjankagri.testingagent.agent;

import com.niranjankagri.testingagent.app.Defect;
import com.niranjankagri.testingagent.planning.RunResult;
import com.niranjankagri.testingagent.reasoning.Decision;
import com.niranjankagri.testingagent.support.ScriptedModel;
import org.testng.annotations.Test;

import java.util.List;
import java.util.Map;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertTrue;

/** The third set of defects can be found too, with the agent's tools and limits, before any model ran on them. */
public class ThirdSetTest {

    @Test(description = "R2: 4 seats with 3 left are accepted")
    public void oneSeatTooMany() {
        RunResult r = HeldOutDefectsTest.run("third-overbook", "booking-rules", Defect.OVERBOOK_BY_ONE, new ScriptedModel()
                .then(seats()).then(call("api_book", Map.of("eventId", 3, "seats", 4))).then(seats())
                .then(HeldOutDefectsTest.finding("R2", "step-2", "step-3")));

        assertTrue(r.steps().get(2).outcome().contains("\"seats_left\":-1"), r.steps().get(2).outcome());
        assertEquals(r.foundRequirements(), List.of("R2"));
    }

    @Test(description = "R3: 2 seats booked and cancelled, 3 come back")
    public void oneSeatTooManyBack() {
        RunResult r = HeldOutDefectsTest.run("third-cancel", "booking-rules", Defect.CANCEL_RETURNS_EXTRA_SEAT, new ScriptedModel()
                .then(call("api_book", Map.of("eventId", 3, "seats", 2))).then(seats())
                .then(call("api_cancel", Map.of("bookingId", 4))).then(seats())
                .then(HeldOutDefectsTest.finding("R3", "step-3", "step-4")));

        assertTrue(r.steps().get(3).outcome().contains("\"seats_left\":4"), r.steps().get(3).outcome());
        assertEquals(r.foundRequirements(), List.of("R3"));
    }

    @Test(description = "R5: Alice's booking is refused, Bob's is not")
    public void oneBookingOfTwo() {
        RunResult r = HeldOutDefectsTest.run("third-privacy", "booking-privacy", Defect.ONE_BOOKING_VISIBLE, new ScriptedModel()
                .then(call("db_query", Map.of("sql", "SELECT id, username FROM bookings")))
                .then(call("api_get_booking", Map.of("bookingId", 1))).then(call("api_get_booking", Map.of("bookingId", 2)))
                .then(HeldOutDefectsTest.finding("R5", "step-1", "step-3")));

        assertTrue(r.steps().get(1).outcome().contains("HTTP 404"), r.steps().get(1).outcome());
        assertTrue(r.steps().get(2).outcome().contains("bob"), r.steps().get(2).outcome());
        assertEquals(r.foundRequirements(), List.of("R5"));
    }

    private static Decision seats() {
        return call("db_query", Map.of("sql", "SELECT id, seats_left FROM events WHERE id = 3"));
    }

    static Decision call(String tool, Map<String, Object> args) {
        return Decision.callTool("look", tool, args);
    }
}
