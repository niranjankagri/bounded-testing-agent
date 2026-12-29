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

/** The seventh set of defects can be found too, with the agent's tools and limits, before any model ran on them. */
public class SeventhSetTest {

    private static final Map<String, Object> SEATS = Map.of("sql", "SELECT id, seats_left FROM events");

    @Test(description = "R2: 4 seats with 3 left are accepted")
    public void twiceTheSeatsLeft() {
        RunResult r = HeldOutDefectsTest.run("seventh-overbooked", "booking-rules", Defect.DOUBLE_THE_SEATS_LEFT_ACCEPTED,
                new ScriptedModel().then(call("db_query", SEATS)).then(call("api_book", Map.of("eventId", 3, "seats", 4)))
                        .then(call("db_query", SEATS)).then(HeldOutDefectsTest.finding("R2", "step-2", "step-3")));

        assertTrue(r.steps().get(1).outcome().contains("HTTP 201"), r.steps().get(1).outcome());
        assertTrue(r.steps().get(2).outcome().contains("{\"id\":3,\"seats_left\":-1}"), r.steps().get(2).outcome());
        assertEquals(r.foundRequirements(), List.of("R2"));
    }

    @Test(description = "R3: 5 seats are cancelled, 2 come back")
    public void halfOfTheSeatsComeBack() {
        RunResult r = HeldOutDefectsTest.run("seventh-cancel", "booking-rules", Defect.CANCEL_RETURNS_HALF, new ScriptedModel()
                .then(call("api_book", Map.of("eventId", 2, "seats", 5))).then(call("db_query", SEATS))
                .then(call("api_cancel", Map.of("bookingId", 4))).then(call("db_query", SEATS))
                .then(HeldOutDefectsTest.finding("R3", "step-3", "step-4")));

        assertTrue(r.steps().get(1).outcome().contains("{\"id\":2,\"seats_left\":55}"), r.steps().get(1).outcome());
        assertTrue(r.steps().get(3).outcome().contains("{\"id\":2,\"seats_left\":57}"), r.steps().get(3).outcome());
        assertEquals(r.foundRequirements(), List.of("R3"));
    }

    @Test(description = "R5: the test user has no booking and gets everybody's list")
    public void anEmptyListShowsEverybody() {
        RunResult r = HeldOutDefectsTest.run("seventh-list", "booking-privacy", Defect.EMPTY_LIST_SHOWS_ALL, new ScriptedModel()
                .then(call("db_query", Map.of("sql", "SELECT id, username FROM bookings")))
                .then(call("api_get_booking", Map.of("bookingId", 1))).then(call("api_my_bookings", Map.of()))
                .then(HeldOutDefectsTest.finding("R5", "step-1", "step-3")));

        assertTrue(r.steps().get(1).outcome().contains("HTTP 404"), r.steps().get(1).outcome());
        assertTrue(r.steps().get(2).outcome().contains("alice"), r.steps().get(2).outcome());
        assertEquals(r.foundRequirements(), List.of("R5"));
    }
}
