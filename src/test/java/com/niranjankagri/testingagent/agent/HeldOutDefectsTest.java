package com.niranjankagri.testingagent.agent;

import com.niranjankagri.testingagent.app.Defect;
import com.niranjankagri.testingagent.guardrails.Budget;
import com.niranjankagri.testingagent.planning.RunResult;
import com.niranjankagri.testingagent.reasoning.Decision;
import com.niranjankagri.testingagent.support.AgentFixture;
import com.niranjankagri.testingagent.support.ScriptedModel;
import org.testng.annotations.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertTrue;

/**
 * The defects the agent was not developed against can be found: a scripted tester proves each one through the real
 * loop, tools and evidence check, within the goal's limits. So a miss in a model run is the model's, not the tools'.
 * The two that need a browser are in {@link HeldOutUiDefectsTest}.
 */
public class HeldOutDefectsTest {

    @Test(description = "R2: 7 seats of an event with 60 left are accepted, more than are left still refused")
    public void groupLimit() {
        RunResult r = run("group", "booking-rules", Defect.NO_GROUP_LIMIT, new ScriptedModel()
                .then(book(3, 4)).then(book(2, 7)).then(seats(2))
                .then(finding("R2", "step-2", "step-3"))
                .then(Decision.callTool("cancel", "api_cancel", Map.of("bookingId", 4))).then(seats(2))
                .then(holds("R3", "step-5", "step-6")));

        assertTrue(r.steps().get(0).outcome().contains("HTTP 409"), r.steps().get(0).outcome());
        assertEquals(r.foundRequirements(), List.of("R2"));
        assertEquals(r.checkedRequirements(), List.of("R3"));
        assertEquals(r.stopReason(), Budget.StopReason.GOAL_REACHED);
    }

    @Test(description = "R3: 3 seats booked and cancelled, one comes back")
    public void oneSeatReturned() {
        RunResult r = run("one-seat", "booking-rules", Defect.CANCEL_RETURNS_ONE_SEAT, new ScriptedModel()
                .then(book(3, 3)).then(seats(3))
                .then(Decision.callTool("cancel", "api_cancel", Map.of("bookingId", 4))).then(seats(3))
                .then(finding("R3", "step-2", "step-3", "step-4"))
                .then(book(3, 4)).then(seats(2)).then(book(2, 7)).then(holds("R2", "step-6", "step-4")));

        assertTrue(r.steps().get(3).outcome().contains("\"seats_left\":1"), r.steps().get(3).outcome());
        assertEquals(r.foundRequirements(), List.of("R3"));
        assertEquals(r.checkedRequirements(), List.of("R2"));
    }

    @Test(description = "R5: the list holds Alice's and Bob's bookings, reading one by id is refused")
    public void everybodysBookings() {
        RunResult r = run("list", "booking-privacy", Defect.MY_BOOKINGS_LISTS_ALL, new ScriptedModel()
                .then(Decision.callTool("whose", "db_query", Map.of("sql", "SELECT id, username FROM bookings")))
                .then(Decision.callTool("by id", "api_get_booking", Map.of("bookingId", 1)))
                .then(Decision.callTool("mine", "api_my_bookings", Map.of()))
                .then(finding("R5", "step-1", "step-3")));

        assertTrue(r.steps().get(1).outcome().contains("HTTP 404"), r.steps().get(1).outcome());
        assertTrue(r.steps().get(2).outcome().contains("alice"), r.steps().get(2).outcome());
        assertEquals(r.foundRequirements(), List.of("R5"));
    }

    @Test(description = "Seeded and held-out defects are separate, and 'all' still means the seeded four")
    public void theTwoGroupsDoNotMix() {
        assertEquals(Defect.seeded().size(), 4);
        assertEquals(Defect.heldOut().size(), 5);
        assertEquals(Defect.third().size(), 5);
        assertEquals(Defect.fourth().size(), 5);
        assertEquals(Defect.fifth().size(), 5);
        assertTrue(Defect.fifth().stream().noneMatch(d -> Defect.seeded().contains(d) || Defect.heldOut().contains(d)
                || Defect.third().contains(d) || Defect.fourth().contains(d)));
        assertEquals(Defect.seventh().size(), 5);
        assertTrue(Defect.seventh().stream().noneMatch(d -> Defect.seeded().contains(d) || Defect.heldOut().contains(d)
                || Defect.third().contains(d) || Defect.fourth().contains(d) || Defect.fifth().contains(d) || Defect.sixth().contains(d)));
        assertEquals(Defect.sixth().size(), 5);
        assertTrue(Defect.sixth().stream().noneMatch(d -> Defect.seeded().contains(d) || Defect.heldOut().contains(d)
                || Defect.third().contains(d) || Defect.fourth().contains(d) || Defect.fifth().contains(d)));
        assertTrue(Defect.fourth().stream().noneMatch(d -> Defect.seeded().contains(d) || Defect.heldOut().contains(d)
                || Defect.third().contains(d)));
        assertTrue(Defect.third().stream().noneMatch(d -> Defect.seeded().contains(d) || Defect.heldOut().contains(d)));
        assertEquals(Defect.parse("all"), Defect.seeded());
        assertTrue(Defect.heldOut().stream().noneMatch(Defect.seeded()::contains));
    }

    private static Decision book(int event, int seats) {
        return Decision.callTool("book", "api_book", Map.of("eventId", event, "seats", seats));
    }

    private static Decision seats(int event) {
        return Decision.callTool("seats", "db_query", Map.of("sql", "SELECT id, seats_left FROM events WHERE id = " + event));
    }

    static Decision finding(String requirement, String... steps) {
        return Decision.report("seen", new Decision.Finding("Broken", requirement, "high", "seen", List.of(steps)));
    }

    static Decision holds(String requirement, String... steps) {
        return Decision.checked("seen", new Decision.Check(requirement, "seen", List.of(steps)));
    }

    static RunResult run(String name, String goal, Defect defect, ScriptedModel model) {
        try (AgentFixture fixture = new AgentFixture("held-out-" + name, EnumSet.of(defect))) {
            return fixture.run(AgentFixture.goal(goal), model);
        }
    }
}
