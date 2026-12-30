package com.niranjankagri.testingagent.evidence;

import com.niranjankagri.testingagent.app.Defect;
import com.niranjankagri.testingagent.planning.RunResult;
import com.niranjankagri.testingagent.reasoning.Decision;
import com.niranjankagri.testingagent.support.AgentFixture;
import com.niranjankagri.testingagent.support.ScriptedModel;
import org.testng.annotations.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;

/**
 * The list of what is still to try, as the model reads it before each step. In the model runs of 28 Dec 2026 no booking or
 * privacy defect of the fourth and fifth set was found: the model repeated calls, never read the seats between booking and
 * cancelling, and tried two of three bookings. It learned what was missing only from a refused claim.
 */
public class StillToTryTest {

    private static final Decision SEATS = call("db_query", Map.of("sql", "SELECT id, seats_left FROM events"));
    private static final String TRIED = "everything was tried.";
    private static final Set<Defect> NONE = EnumSet.noneOf(Defect.class);

    @Test(description = "R3: one step at a time, for the booking the run has: book, read, cancel, read again, then nothing")
    public void theReadingAroundACancellation() {
        List<String> r3 = lines("cancel", "booking-rules", "R3", NONE, book(3, 3), SEATS, call("api_cancel", Map.of("bookingId", 4)), SEATS);

        assertEquals(r3.get(0), "- R3: call api_book once, for a few seats that are left");
        assertEquals(r3.get(1), "- R3: do not book again: read the seats left of event 3 with db_query, then call api_cancel for booking 4");
        assertEquals(r3.get(2), "- R3: call api_cancel for booking 4");
        assertEquals(r3.get(3), "- R3: read the seats left of event 3 again with db_query, before the next booking or cancellation");
        assertTrue(r3.get(4).contains(TRIED), r3.get(4));
    }

    @Test(description = "R3: cancelled without a reading before it, a new booking is asked for")
    public void aCancellationWithoutAReadingDoesNotCount() {
        List<String> r3 = lines("unread", "booking-rules", "R3", NONE, book(3, 3), call("api_cancel", Map.of("bookingId", 4)), SEATS);

        assertEquals(r3.get(3), r3.get(0));
    }

    @Test(description = "R3: with two bookings, the one whose event was read since is cancelled first")
    public void theBookingThatWasReadIsNamed() {
        List<String> r3 = lines("two", "booking-rules", "R3", NONE, book(3, 3), call("api_get_event", Map.of("eventId", 3)), book(2, 2));

        assertEquals(r3.get(3), "- R3: call api_cancel for booking 4");
    }

    @Test(description = "R2: tried through the API only, a second kind of tool is asked for before the claim")
    public void oneKindOfToolIsNotEnough() {
        List<String> r2 = lines("one-kind", "booking-rules", "R2", NONE, call("api_list_events", Map.of()), book(3, 4), book(2, 7), SEATS);

        assertEquals(r2.get(3), "- R2: confirm what you saw with another kind of tool, for example db_query");
        assertTrue(r2.get(4).contains(TRIED), r2.get(4));
    }

    @Test(description = "R2: once the seats are read, the booking is named with its event and its number of seats")
    public void theBookingToTryIsNamed() {
        List<String> r2 = lines("named", "booking-rules", "R2", NONE, call("api_list_events", Map.of()), book(3, 4), book(2, 7));

        assertTrue(r2.get(0).startsWith("- R2: read the seats left of an event, then call api_book with more than that"), r2.get(0));
        assertEquals(r2.get(1), "- R2: call api_book with 4 seats for event 3, which has 3 left; "
                + "call api_book with 7 seats for event 1, which has 38 left");
        assertEquals(r2.get(2), "- R2: call api_book with 7 seats for event 1, which has 38 left");
        assertTrue(r2.get(3).contains("another kind of tool"), r2.get(3));
    }

    @Test(description = "R3: a finding from the database alone is pointed to the cancellation, however late it came")
    public void theRefusalNamesTheCancellation() {
        ScriptedModel model = new ScriptedModel().then(call("api_list_events", Map.of())).then(call("api_get_event", Map.of("eventId", 1)))
                .then(call("api_get_event", Map.of("eventId", 2))).then(call("api_get_event", Map.of("eventId", 3)))
                .then(book(3, 3)).then(SEATS).then(call("api_cancel", Map.of("bookingId", 4))).then(SEATS)
                .then(Decision.report("seen", new Decision.Finding("Not back", "R3", "high", "seen", List.of("step-6", "step-8"))))
                .then(Decision.report("seen", new Decision.Finding("Not back", "R3", "high", "seen", List.of("step-6", "step-7", "step-8"))))
                .then(Decision.ask("stop here"));
        RunResult r = run("late-cancel", "booking-rules", EnumSet.of(Defect.CANCEL_KEEPS_SEATS), model);

        assertTrue(r.rejectedFindings().get(0).contains("if it shows it: step-7 (API, api_cancel), "), r.rejectedFindings().toString());
        assertEquals(r.foundRequirements(), List.of("R3"));
    }

    @Test(description = "R5: a list with LIMIT is not the list; then every booking by its id, then the user's own list")
    public void everyBookingOfTheOthers() {
        List<String> r5 = lines("privacy", "booking-privacy", "R5", NONE,
                call("db_query", Map.of("sql", "SELECT id, username FROM bookings WHERE username != 'qa_agent' LIMIT 1")),
                call("db_query", Map.of("sql", "SELECT id, username FROM bookings WHERE username != 'qa_agent'")),
                call("api_get_booking", Map.of("bookingId", 1)), call("api_get_booking", Map.of("bookingId", 2)),
                call("api_get_booking", Map.of("bookingId", 3)), call("api_my_bookings", Map.of()));

        assertTrue(r5.get(1).contains("with one db_query without LIMIT"), r5.get(1));
        assertEquals(r5.get(2), "- R5: call api_get_booking for booking 1, 2, 3; call api_my_bookings");
        assertEquals(r5.get(4), "- R5: call api_get_booking for booking 3; call api_my_bookings");
        assertEquals(r5.get(5), "- R5: call api_my_bookings");
        assertTrue(r5.get(6).contains(TRIED), r5.get(6));
    }

    @Test(description = "The list is the same on a broken build: that a defect was seen is never given away")
    public void theListDoesNotGiveADefectAway() {
        Decision[] rules = {SEATS, book(3, 4), book(2, 7), SEATS};
        List<String> broken = lines("rules-broken", "booking-rules", "R2", EnumSet.of(Defect.NO_GROUP_LIMIT, Defect.OVERBOOKING), rules);
        assertEquals(broken, lines("rules-right", "booking-rules", "R2", NONE, rules));
        assertTrue(broken.get(4).contains(TRIED), broken.get(4));

        Decision[] cancel = {book(3, 3), SEATS, call("api_cancel", Map.of("bookingId", 4)), SEATS};
        assertEquals(lines("cancel-broken", "booking-rules", "R3", EnumSet.of(Defect.CANCEL_KEEPS_SEATS), cancel),
                lines("cancel-right", "booking-rules", "R3", NONE, cancel));

        Decision[] privacy = {call("db_query", Map.of("sql", "SELECT id, username FROM bookings")),
                call("api_get_booking", Map.of("bookingId", 1)), call("api_get_booking", Map.of("bookingId", 2)),
                call("api_get_booking", Map.of("bookingId", 3)), call("api_my_bookings", Map.of())};
        assertEquals(lines("privacy-broken", "booking-privacy", "R5", EnumSet.of(Defect.OTHERS_BOOKING_VISIBLE), privacy),
                lines("privacy-right", "booking-privacy", "R5", NONE, privacy));
    }

    @Test(description = "A settled requirement leaves the list; the other one stays")
    public void aSettledRequirementIsNotListed() {
        ScriptedModel model = new ScriptedModel().then(SEATS).then(book(3, 4)).then(SEATS)
                .then(Decision.report("seen", new Decision.Finding("Broken", "R2", "high", "seen", List.of("step-2", "step-3"))))
                .then(Decision.ask("stop here"));
        RunResult r = run("settled", "booking-rules", EnumSet.of(Defect.OVERBOOKING), model);

        assertEquals(r.foundRequirements(), List.of("R2"));
        String last = model.prompts().get(4).user();
        assertFalse(last.contains("- R2: everything"), last);
        assertTrue(last.contains("- R3: call api_cancel for booking 4"), last);
    }

    /** The line of one requirement in each prompt of a run: before the first step, after it, after the second ... */
    private static List<String> lines(String name, String goal, String requirement, Set<Defect> defects, Decision... steps) {
        ScriptedModel model = new ScriptedModel();
        for (Decision step : steps) {
            model.then(step);
        }
        run(name, goal, defects, model.then(Decision.ask("stop here")));
        return model.prompts().stream().map(p -> p.user().substring(p.user().indexOf("# Still to try")).lines()
                .filter(l -> l.startsWith("- " + requirement + ": ")).findFirst().orElseThrow()).toList();
    }

    private static RunResult run(String name, String goal, Set<Defect> defects, ScriptedModel model) {
        try (AgentFixture fixture = new AgentFixture("still-to-try-" + name, defects)) {
            return fixture.run(AgentFixture.goal(goal), model);
        }
    }

    private static Decision book(int event, int seats) {
        return call("api_book", Map.of("eventId", event, "seats", seats));
    }

    private static Decision call(String tool, Map<String, Object> arguments) {
        return Decision.callTool("do", tool, arguments);
    }
}
