package com.niranjankagri.testingagent.evidence;

import com.niranjankagri.testingagent.memory.KnowledgeBase;
import com.niranjankagri.testingagent.memory.RunMemory;
import com.niranjankagri.testingagent.reasoning.Decision;
import com.niranjankagri.testingagent.tools.Readings;
import com.niranjankagri.testingagent.tools.ToolResult;
import com.niranjankagri.testingagent.tools.ToolSpec;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.expectThrows;

/**
 * "It holds" needs every part of the requirement tried. In the model runs of 27 Dec 2026 "R2 holds" was accepted after
 * 7 seats of a sold-out event were refused, which says nothing about the limit of 6, and "R5 holds" without a look at
 * the list of bookings.
 */
public class TriedBeforeHoldsTest {

    private static final String NO_LIMIT_TRIAL = "not every part of it was tried: "
            + "call api_book with more than 6 seats for an event that has at least that many left";

    private final EvidenceCheck check = new EvidenceCheck(KnowledgeBase.load(Path.of("knowledge")), List.of("R2", "R4", "R5", "R6"));
    private RunMemory memory;

    @BeforeMethod
    public void newRun() {
        memory = new RunMemory();
    }

    @Test(description = "The recorded wrong claim: 4 with 3 left refused, 3 booked, then 7 refused with none left")
    public void aRefusalForAnotherReasonProvesNoLimit() {
        seats(3, 3);
        book(3, 4, false);
        book(3, 3, true);
        seats(3, 0);
        book(3, 7, false);

        assertEquals(holds("R2"), NO_LIMIT_TRIAL);
    }

    @Test(description = "Both refusals, each for the reason under test")
    public void bothLimitsTried() {
        seats(3, 3);
        seats(2, 60);
        book(3, 4, false);
        assertEquals(holds("R2"), "not every part of it was tried: call api_book with 7 seats for event 2, which has 60 left");

        book(2, 7, false);
        assertNull(holds("R2"));
    }

    @Test(description = "7 seats with exactly 7 left test the limit, with 6 left they do not")
    public void theBoundary() {
        seats(3, 3);
        book(3, 4, false);
        seats(2, 6);
        book(2, 7, false);
        assertEquals(holds("R2"), NO_LIMIT_TRIAL);

        seats(2, 7);
        book(2, 7, false);
        assertNull(holds("R2"));
    }

    @Test(description = "More seats than are left, but over 6 too: the limit per booking could be the reason")
    public void tooManyForBothReasonsIsNoTrial() {
        seats(3, 3);
        seats(2, 60);
        book(3, 7, false);
        book(2, 7, false);

        assertEquals(holds("R2"), "not every part of it was tried: "
                + "call api_book with 4 seats for event 3, which has 3 left");
    }

    @Test(description = "After a booking the seats left are unknown until they are read again")
    public void anOldReadingDoesNotCount() {
        seats(3, 3);
        seats(2, 60);
        book(3, 4, false);
        book(2, 2, true);
        book(2, 7, false);

        assertEquals(holds("R2"), NO_LIMIT_TRIAL);
    }

    @Test(description = "A booking that should have been refused contradicts the claim, also with a refused one after it")
    public void anAcceptedBookingContradictsIt() {
        seats(3, 3);
        seats(2, 60);
        book(3, 4, false);
        book(2, 7, true);
        seats(2, 53);
        book(2, 8, false);

        assertEquals(holds("R2"), "your own steps contradict it: step-4 booked 7 seats of event 2 with 60 left");
        assertNull(check.problem(new Decision.Finding("7 seats", "R2", "high", "seen", List.of("step-1", "step-4")), memory));
    }

    @Test(description = "The recorded false finding of 29 Dec: both bookings over a limit refused, one within it accepted")
    public void refusedBookingsDoNotBreakTheLimit() {
        seats(3, 3);
        seats(1, 38);
        book(3, 4, false);
        book(1, 7, false);
        book(1, 5, true);
        seats(1, 33);

        assertEquals(broken("R2"), "no booking over a limit was accepted in this run; the app refused step-3, step-4");
    }

    @Test(description = "Nothing was booked at all: not proved either")
    public void withoutABookingTheLimitIsNotBroken() {
        seats(3, 3);
        call("api_get_event", ToolSpec.Family.API, Map.of("eventId", 3), Map.of("status", 200));

        assertEquals(broken("R2"), "no booking over a limit was accepted in this run");
    }

    @Test(description = "Accepted over the seats left, over 6, on a sold-out event, after an unread change, or a count below zero")
    public void whatCanBreakTheLimitIsLeftToTheModel() {
        seats(3, 3);
        book(3, 4, true);
        assertNull(broken("R2"), "over the seats left");

        newRun();
        seats(2, 60);
        book(2, 7, true);
        assertNull(broken("R2"), "over 6");

        newRun();
        seats(3, 0);
        book(3, 1, true);
        assertNull(broken("R2"), "sold out");

        newRun();
        seats(3, 3);
        book(3, 2, true);
        book(3, 2, true);
        assertNull(broken("R2"), "seats left unknown");

        newRun();
        seats(3, -1);
        book(3, 4, false);
        assertNull(broken("R2"), "below zero");
    }

    @Test(description = "R4: the price the API returns has to be read from the API, the database is not enough")
    public void thePriceOfTheApi() {
        call("db_query", ToolSpec.Family.DATABASE, Map.of(), Map.of(Readings.KEY, List.of(Readings.of(1, Readings.PRICE, 5200))));
        call("ui_view_events", ToolSpec.Family.UI, Map.of(), Map.of(Readings.KEY, List.of(Readings.of(1, Readings.PRICE, 5200))));
        page(1);
        assertEquals(holdsWith("R4", "step-1", "step-2"), "not every part of it was tried: call api_list_events");

        call("api_list_events", ToolSpec.Family.API, Map.of(), Map.of(Readings.KEY, List.of(Readings.of(1, Readings.PRICE, 5400))));
        assertEquals(holdsWith("R4", "step-1", "step-2").substring(0, 32), "your own readings contradict it:");
    }

    @Test(description = "R5: every booking of another customer by its id, and the user's own list")
    public void bothWaysToABooking() {
        seats(3, 3);
        call("api_get_booking", ToolSpec.Family.API, Map.of("bookingId", 2), Map.of("status", 404));
        assertEquals(holds("R5"), "not every part of it was tried: list the id and username of all bookings with one db_query "
                + "without LIMIT, then call api_get_booking for every one of another customer; call api_my_bookings");

        call("db_query", ToolSpec.Family.DATABASE, Map.of(), Map.of(Readings.LISTED, List.of("1", "2")));
        assertEquals(holds("R5"), "not every part of it was tried: call api_get_booking for booking 1; call api_my_bookings");

        call("api_get_booking", ToolSpec.Family.API, Map.of("bookingId", 1), Map.of("status", 404));
        assertEquals(holds("R5"), "not every part of it was tried: call api_my_bookings");

        call("api_my_bookings", ToolSpec.Family.API, Map.of(), Map.of("status", 200));
        assertNull(holds("R5"));
    }

    @Test(description = "R6: every page of an event the run knows, the missing ones are named")
    public void everyPage() {
        seats(1, 38);
        seats(2, 60);
        seats(3, 3);
        page(3);
        page(1);
        assertEquals(holdsWith("R6", "step-4", "step-5"), "not every part of it was tried: call ui_view_event for event 2");

        page(2);
        assertNull(holdsWith("R6", "step-4", "step-5"));
    }

    @Test(description = "A line in the approved file that names no tool or requirement fails at once")
    public void aWrongLineIsAnError() throws IOException {
        Path folder = Files.createDirectories(Path.of("target", "test-runs", "wrong-trial"));
        Files.copy(Path.of("knowledge", "defect-history.md"), folder.resolve("defect-history.md"),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        String good = Files.readString(Path.of("knowledge", "requirements.md"));
        for (String wrong : List.of("- R5: api_all_bookings called. Why.", "- R9: api_my_bookings called. Why.",
                "- R5: look at the list. Why.")) {
            Files.writeString(folder.resolve("requirements.md"),
                    good.replaceFirst("- R5: api_my_bookings called[^\\r\\n]+", wrong));
            IllegalStateException e = expectThrows(IllegalStateException.class, () -> KnowledgeBase.load(folder));
            assertEquals(e.getMessage().contains(wrong), true, e.getMessage());
        }
    }

    private String broken(String requirement) {
        String api = memory.steps().stream().filter(s -> s.family() == ToolSpec.Family.API).findFirst().orElseThrow().id();
        return check.problem(new Decision.Finding("Broken", requirement, "high", "seen", List.of("step-1", api)), memory);
    }

    private String holds(String requirement) {
        String api = memory.steps().stream().filter(s -> s.family() == ToolSpec.Family.API).findFirst().orElseThrow().id();
        return holdsWith(requirement, "step-1", api);
    }

    private String holdsWith(String requirement, String... steps) {
        return check.problem(new Decision.Check(requirement, "seen", List.of(steps)), memory);
    }

    private void seats(int event, int left) {
        call("db_query", ToolSpec.Family.DATABASE, Map.of(), Map.of(Readings.KEY, List.of(Readings.of(event, Readings.SEATS, left))));
    }

    private void page(int event) {
        call("ui_view_event", ToolSpec.Family.UI, Map.of("eventId", event),
                Map.of(Readings.KEY, List.of(Readings.of(event, Readings.LOAD_TIME, 40))));
    }

    private void book(int event, int seats, boolean accepted) {
        Map<String, Object> data = new LinkedHashMap<>(Map.of("status", accepted ? 201 : 409));
        if (accepted) {
            data.put(Readings.CHANGED, String.valueOf(event));
        }
        call("api_book", ToolSpec.Family.API, Map.of("eventId", event, "seats", seats), data);
    }

    private void call(String tool, ToolSpec.Family family, Map<String, Object> args, Map<String, Object> data) {
        int n = memory.nextNumber();
        memory.add(new RunMemory.Step("step-" + n, n, Decision.callTool("do", tool, args),
                ToolResult.executed("done", data), family, "done"));
    }
}
