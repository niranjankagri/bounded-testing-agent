package com.niranjankagri.testingagent.evidence;

import com.niranjankagri.testingagent.app.Defect;
import com.niranjankagri.testingagent.memory.KnowledgeBase;
import com.niranjankagri.testingagent.memory.RunMemory;
import com.niranjankagri.testingagent.planning.RunResult;
import com.niranjankagri.testingagent.reasoning.Decision;
import com.niranjankagri.testingagent.support.AgentFixture;
import com.niranjankagri.testingagent.support.ScriptedModel;
import com.niranjankagri.testingagent.tools.Readings;
import com.niranjankagri.testingagent.tools.ToolResult;
import com.niranjankagri.testingagent.tools.ToolSpec;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNull;

/**
 * A claim about cancelling needs the seat count right before and right after the cancellation. In three recorded model
 * runs (25 and 26 Dec 2026) the model booked 3 seats, cancelled, read 3 left and reported "seats not returned" on the
 * build where they were: it had never read the 0 in between.
 */
public class ReadAroundChangeTest {

    private static final KnowledgeBase KNOWLEDGE = KnowledgeBase.load(Path.of("knowledge"));
    private static final String ADVICE = "; read it between the booking and api_cancel, and again after";

    private final EvidenceCheck check = new EvidenceCheck(KNOWLEDGE, List.of("R2", "R3"));
    private RunMemory memory;

    @BeforeMethod
    public void newRun() {
        memory = new RunMemory();
    }

    @Test(description = "Read, book, cancel, read: refused, whether the claim is 'broken' or 'holds'")
    public void noReadingBetweenBookingAndCancelling() {
        read(3);
        change("api_book", 3);
        change("api_cancel", 3);
        read(3);

        String why = "seats left of event 3 was not read right before api_cancel (step-3)" + ADVICE;
        assertEquals(broken("R3"), why);
        assertEquals(holds("R3"), why);
    }

    @Test(description = "Book, read, cancel, read: judged, in both directions")
    public void readingsOnBothSidesAreEnough() {
        change("api_book", 3);
        read(3);
        change("api_cancel", 3);
        read(3);

        assertNull(broken("R3"));
        assertNull(holds("R3"));
    }

    @Test
    public void noReadingAfterCancelling() {
        change("api_book", 3);
        read(3);
        change("api_cancel", 3);

        assertEquals(broken("R3"), "seats left of event 3 was not read after api_cancel (step-3)" + ADVICE);
    }

    @Test(description = "A reading after the next booking says nothing about the cancellation")
    public void anotherBookingBeforeTheSecondReading() {
        change("api_book", 3);
        read(3);
        change("api_cancel", 3);
        change("api_book", 3);
        read(3);

        assertEquals(broken("R3"), "seats left of event 3 was not read after api_cancel (step-3)" + ADVICE);
    }

    @Test(description = "The seats of another event do not count, and neither does a booking of another event")
    public void eventsAreKeptApart() {
        change("api_book", 3);
        read(2);
        change("api_cancel", 3);
        read(3);
        assertEquals(broken("R3"), "seats left of event 3 was not read right before api_cancel (step-3)" + ADVICE);

        newRun();
        change("api_book", 3);
        read(3);
        change("api_book", 2);
        change("api_cancel", 3);
        read(3);
        assertNull(broken("R3"));
    }

    @Test(description = "One cancellation read on both sides is enough, whatever came before or after it")
    public void aSecondAttemptIsAccepted() {
        change("api_book", 3);
        change("api_cancel", 3);
        change("api_book", 3);
        read(3);
        change("api_cancel", 3);
        read(3);
        change("api_book", 3);
        change("api_cancel", 3);

        assertNull(holds("R3"));
    }

    @Test
    public void nothingWasCancelled() {
        change("api_book", 3);
        read(3);
        read(3);

        assertEquals(holds("R3"), "no api_cancel has succeeded in this run" + ADVICE);
    }

    @Test(description = "Only the requirement about cancelling is affected")
    public void otherRequirementsAreNotAffected() {
        read(3);
        change("api_book", 3);

        assertNull(broken("R2"));
        assertFalse(holds("R2").contains("api_cancel"), holds("R2"));
    }

    @Test(description = "The recorded false finding, through the real loop, app and tools on the hardened build")
    public void theRecordedFalseFindingIsRefused() {
        Decision.Finding finding = new Decision.Finding("Seats not returned", "R3", "high", "3 before, 3 after",
                List.of("step-3", "step-4"));
        ScriptedModel model = new ScriptedModel()
                .then(Decision.callTool("refused, so it changes nothing", "api_book", Map.of("eventId", 3, "seats", 4)))
                .then(Decision.callTool("book", "api_book", Map.of("eventId", 3, "seats", 3)))
                .then(Decision.callTool("cancel", "api_cancel", Map.of("bookingId", 4)))
                .then(Decision.callTool("seats", "db_query", Map.of("sql", "SELECT seats_left FROM events WHERE id = 3")))
                .then(Decision.report("not returned", finding))
                .then(Decision.finish("done"));
        RunResult r;
        try (AgentFixture fixture = new AgentFixture("cancel-not-read", EnumSet.noneOf(Defect.class))) {
            r = fixture.run(AgentFixture.goal("booking-rules"), model);
        }
        assertEquals(r.foundRequirements(), List.of());
        assertEquals(r.rejectedFindings().size(), 1, r.rejectedFindings().toString());
        assertEquals(r.rejectedFindings().get(0).substring(r.rejectedFindings().get(0).indexOf("seats left")),
                "seats left of event 3 was not read right before api_cancel (step-3)" + ADVICE);
    }

    private String broken(String requirement) {
        return check.problem(new Decision.Finding("Broken", requirement, "high", "seen", firstOfEachKind()), memory);
    }

    private String holds(String requirement) {
        return check.problem(new Decision.Check(requirement, "seen", firstOfEachKind()), memory);
    }

    /** One API step and one database step, so only the rule under test can refuse the claim. */
    private List<String> firstOfEachKind() {
        return List.of(ToolSpec.Family.API, ToolSpec.Family.DATABASE).stream()
                .map(f -> memory.steps().stream().filter(s -> s.family() == f).findFirst().orElseThrow().id()).toList();
    }

    private void read(int event) {
        add("db_query", ToolSpec.Family.DATABASE, Map.of(Readings.KEY, List.of(Readings.of(event, Readings.SEATS, 3))));
    }

    private void change(String tool, int event) {
        add(tool, ToolSpec.Family.API, Map.of(Readings.CHANGED, String.valueOf(event)));
    }

    private void add(String tool, ToolSpec.Family family, Map<String, Object> data) {
        int n = memory.nextNumber();
        memory.add(new RunMemory.Step("step-" + n, n, Decision.callTool("test", tool, Map.of()),
                ToolResult.executed("test", data), family, "test"));
    }
}
