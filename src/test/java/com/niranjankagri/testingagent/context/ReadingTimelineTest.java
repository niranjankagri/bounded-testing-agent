package com.niranjankagri.testingagent.context;

import com.niranjankagri.testingagent.app.Defect;
import com.niranjankagri.testingagent.reasoning.Decision;
import com.niranjankagri.testingagent.support.AgentFixture;
import com.niranjankagri.testingagent.support.ScriptedModel;
import org.testng.annotations.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;

/**
 * What the model reads about the seats after booking and cancelling, with the real app, tools and loop. The
 * defect run follows model run 51879364671 (26 Dec 2026), where the model saw every number and still did not
 * report R3.
 */
public class ReadingTimelineTest {

    private static final Decision SEATS_IN_API = Decision.callTool("read", "api_get_event", Map.of("eventId", 3));
    private static final Decision SEATS_IN_DB = Decision.callTool("read", "db_query",
            Map.of("sql", "SELECT seats_left FROM events WHERE id = 3"));

    @Test
    public void onTheDefectBuildTheSeatsLineShowsTheCancellationAndBothReadings() {
        String prompt = lastPrompt("timeline-defects", EnumSet.allOf(Defect.class), "booking-rules", List.of(
                SEATS_IN_API, book(4), SEATS_IN_DB, cancel(4), SEATS_IN_DB));

        assertTrue(prompt.contains("- event 3, seats left: 3 (step-1 api_get_event), [step-2 api_book 4 seats: HTTP 201], "
                + "-1 (step-3 db_query), [step-4 api_cancel booking 4 of 4 seats: HTTP 200], -1 (step-5 db_query)\n"), prompt);
        assertTrue(prompt.contains("Data-changing calls left: 2 of 4"), prompt);
    }

    @Test
    public void onTheHardenedBuildTheSameLineShowsTheSeatsComingBack() {
        // Without the reading between booking and cancelling: the false R3 finding of model run 51736650800
        String prompt = lastPrompt("timeline-hardened", Set.of(), "booking-rules", List.of(
                SEATS_IN_API, book(3), cancel(4), SEATS_IN_DB));

        assertTrue(prompt.contains("- event 3, seats left: 3 (step-1 api_get_event), [step-2 api_book 3 seats: HTTP 201], "
                + "[step-3 api_cancel booking 4 of 3 seats: HTTP 200], 3 (step-4 db_query)\n"), prompt);
    }

    @Test
    public void aChangeNotReadBackIsNamedAndARefusedBookingUsesUpACall() {
        String prompt = lastPrompt("timeline-refused", Set.of(), "booking-rules", List.of(SEATS_IN_API, book(4)));

        assertTrue(prompt.contains("[step-2 api_book 4 seats: HTTP 409], not read since step-2\n"), prompt);
        assertTrue(prompt.contains("Data-changing calls left: 3 of 4"), prompt);
    }

    @Test
    public void oneReadingOfAValueIsNotListed() {
        String prompt = lastPrompt("timeline-single", Set.of(), "booking-rules", List.of(SEATS_IN_API));

        assertFalse(prompt.contains("# Your readings side by side"), prompt);
    }

    @Test
    public void aRefusedCancellationIsNotShownAsAChange() {
        // Booking 1 is Alice's: the app refuses, no event is touched
        String prompt = lastPrompt("timeline-refused-cancel", Set.of(), "booking-rules", List.of(
                SEATS_IN_API, cancel(1), SEATS_IN_API));

        assertTrue(prompt.contains("- event 3, seats left: 3 (step-1 api_get_event), 3 (step-3 api_get_event)\n"), prompt);
    }

    private static Decision book(int seats) {
        return Decision.callTool("book", "api_book", Map.of("eventId", 3, "seats", seats));
    }

    private static Decision cancel(int booking) {
        return Decision.callTool("cancel", "api_cancel", Map.of("bookingId", booking));
    }

    /** Runs the calls and returns the prompt that follows the last one. */
    private static String lastPrompt(String name, Set<Defect> defects, String goal, List<Decision> calls) {
        ScriptedModel model = new ScriptedModel();
        calls.forEach(model::then);
        model.then(Decision.finish("done"));
        try (AgentFixture fixture = new AgentFixture(name, defects)) {
            fixture.run(AgentFixture.goal(goal), model);
        }
        return model.prompts().get(calls.size()).user();
    }
}
