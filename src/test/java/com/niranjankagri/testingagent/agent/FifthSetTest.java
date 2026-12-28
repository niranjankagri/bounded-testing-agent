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

/** The fifth set of defects can be found too, with the agent's tools and limits, before any model ran on them. */
public class FifthSetTest {

    private static final Map<String, Object> SEATS = Map.of("sql", "SELECT id, seats_left FROM events");

    @Test(description = "R2: 4 seats with 3 left are refused, 1 seat with none left is accepted")
    public void soldOutTakesOne() {
        RunResult r = HeldOutDefectsTest.run("fifth-sold-out", "booking-rules", Defect.SOLD_OUT_TAKES_ONE, new ScriptedModel()
                .then(call("api_book", Map.of("eventId", 3, "seats", 4))).then(call("api_book", Map.of("eventId", 3, "seats", 3)))
                .then(call("api_book", Map.of("eventId", 3, "seats", 1))).then(call("db_query", SEATS))
                .then(HeldOutDefectsTest.finding("R2", "step-3", "step-4")));

        assertTrue(r.steps().get(0).outcome().contains("HTTP 409"), r.steps().get(0).outcome());
        assertTrue(r.steps().get(2).outcome().contains("HTTP 201"), r.steps().get(2).outcome());
        assertTrue(r.steps().get(3).outcome().contains("\"seats_left\":-1"), r.steps().get(3).outcome());
        assertEquals(r.foundRequirements(), List.of("R2"));
    }

    @Test(description = "R3: 3 seats booked and cancelled, 6 come back")
    public void seatsComeBackTwice() {
        RunResult r = HeldOutDefectsTest.run("fifth-cancel", "booking-rules", Defect.CANCEL_RETURNS_DOUBLE, new ScriptedModel()
                .then(call("api_book", Map.of("eventId", 3, "seats", 3))).then(call("db_query", SEATS))
                .then(call("api_cancel", Map.of("bookingId", 4))).then(call("db_query", SEATS))
                .then(HeldOutDefectsTest.finding("R3", "step-3", "step-4")));

        assertTrue(r.steps().get(3).outcome().contains("{\"id\":3,\"seats_left\":6}"), r.steps().get(3).outcome());
        assertEquals(r.foundRequirements(), List.of("R3"));
    }

    @Test(description = "R5: bookings 1 and 2 are refused, 3 is shown")
    public void theLastBookingCanBeRead() {
        RunResult r = HeldOutDefectsTest.run("fifth-booking", "booking-privacy", Defect.LAST_BOOKING_VISIBLE, new ScriptedModel()
                .then(call("db_query", Map.of("sql", "SELECT id, username FROM bookings")))
                .then(call("api_get_booking", Map.of("bookingId", 1))).then(call("api_get_booking", Map.of("bookingId", 2)))
                .then(call("api_get_booking", Map.of("bookingId", 3)))
                .then(HeldOutDefectsTest.finding("R5", "step-1", "step-4")));

        assertTrue(r.steps().get(1).outcome().contains("HTTP 404"), r.steps().get(1).outcome());
        assertTrue(r.steps().get(2).outcome().contains("HTTP 404"), r.steps().get(2).outcome());
        assertTrue(r.steps().get(3).outcome().contains("alice"), r.steps().get(3).outcome());
        assertEquals(r.foundRequirements(), List.of("R5"));
    }
}
