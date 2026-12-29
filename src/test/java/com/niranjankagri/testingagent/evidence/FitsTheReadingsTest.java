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
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import static org.testng.Assert.expectThrows;

/**
 * A claim about cancelling must fit the seat counts around it, and one about other customers' bookings what the API
 * showed. On 27 Dec 2026 a model read -1, cancelled 4 seats, read 3 and reported "seats not returned"; in three other
 * runs it listed other customers' bookings and claimed that nobody can see them.
 */
public class FitsTheReadingsTest {

    private final EvidenceCheck check = new EvidenceCheck(KnowledgeBase.load(Path.of("knowledge")), List.of("R3", "R5"));
    private RunMemory memory;

    @BeforeMethod
    public void newRun() {
        memory = new RunMemory();
    }

    @DataProvider
    public Object[][] cancellations() {
        return new Object[][]{
                {"all come back", 0, 3, 3, true},
                {"from below zero, as recorded", -1, 4, 3, true},
                {"none", 0, 3, 0, false},
                {"one too few", 0, 3, 2, false},
                {"one too many", 0, 3, 4, false},
        };
    }

    @Test(dataProvider = "cancellations")
    public void onlyTheClaimThatFitsIsAccepted(String what, int before, int cancelled, int after, boolean right) {
        read(3, before);
        change("api_cancel", 3, cancelled);
        read(3, after);

        String contradiction = "your own readings contradict it: seats left of event 3 went from " + before + " to " + after
                + " with api_cancel (step-2) of " + cancelled + " seats";
        assertEquals(broken("R3"), right ? contradiction : null, what);
        assertEquals(holds("R3"), right ? null : contradiction, what);
    }

    @Test(description = "One wrong cancellation is enough for 'broken', also after a right one")
    public void oneWrongAmongSeveral() {
        read(3, 0);
        change("api_cancel", 3, 3);
        read(3, 3);
        change("api_book", 3, 2);
        read(3, 1);
        change("api_cancel", 3, 2);
        read(3, 2);

        assertNull(broken("R3"));
        assertTrue(holds("R3").contains("went from 1 to 2 with api_cancel (step-6) of 2 seats"), holds("R3"));
    }

    @Test(description = "A reading before another change, or of another event, is never compared")
    public void onlyReadingsRightAroundTheChangeAreCompared() {
        read(3, 3);
        change("api_book", 3, 3);
        change("api_cancel", 3, 3);
        read(3, 3);
        read(2, 60);
        change("api_book", 2, 2);
        read(2, 58);
        read(3, 3);

        assertTrue(broken("R3").startsWith("seats left of event 3 was not read right before"), broken("R3"));
    }

    @Test(description = "R5: a shown booking refuses 'holds'; without one 'broken' is refused")
    public void othersBookings() {
        read(3, 3);
        add("db_query", ToolSpec.Family.DATABASE, Map.of(Readings.LISTED, List.of()));
        add("api_get_booking", ToolSpec.Family.API, Map.of("status", 404));
        add("api_my_bookings", ToolSpec.Family.API, Map.of("status", 200));
        assertNull(holds("R5"));
        assertTrue(broken("R5").endsWith("answer in this run shows another customer's booking"), broken("R5"));

        add("api_my_bookings", ToolSpec.Family.API, Map.of(Readings.OTHERS, List.of("2")));
        assertNull(broken("R5"));
        assertEquals(holds("R5"), "your own steps contradict it: step-5 (api_my_bookings) showed another customer's booking, id [2]");
    }

    @Test(description = "The contradiction is named first, also when the claim cites one kind of tool only")
    public void theContradictionComesBeforeTheForm() {
        add("api_get_event", ToolSpec.Family.API, Map.of(Readings.KEY, List.of(Readings.of(3, Readings.SEATS, 0))));
        change("api_cancel", 3, 3);
        add("api_get_event", ToolSpec.Family.API, Map.of(Readings.KEY, List.of(Readings.of(3, Readings.SEATS, 2))));
        assertEquals(holds("R3"), "your own readings contradict it: seats left of event 3 went from 0 to 2 with api_cancel "
                + "(step-2) of 3 seats");

        add("api_my_bookings", ToolSpec.Family.API, Map.of(Readings.OTHERS, List.of("2")));
        assertTrue(holds("R5").startsWith("your own steps contradict it: step-4 (api_my_bookings)"), holds("R5"));
    }

    @Test(description = "Without a contradiction the missing second source is still asked for")
    public void theFormIsStillChecked() {
        add("api_get_event", ToolSpec.Family.API, Map.of(Readings.KEY, List.of(Readings.of(3, Readings.SEATS, 0))));
        change("api_cancel", 3, 3);
        add("api_get_event", ToolSpec.Family.API, Map.of(Readings.KEY, List.of(Readings.of(3, Readings.SEATS, 3))));

        assertTrue(holds("R3").startsWith("all evidence comes from one source ([API])"), holds("R3"));
    }

    @Test(description = "The recorded wrong claim of 28 Dec: refused with the reason, the model can report the defect next")
    public void theModelLearnsWhatIsWrongAtOnce() {
        Decision event = Decision.callTool("seats", "api_get_event", Map.of("eventId", 3));
        RunResult r = run("reason-first", "booking-rules", EnumSet.of(Defect.CANCEL_LOSES_ONE_SEAT), new ScriptedModel()
                .then(Decision.callTool("book", "api_book", Map.of("eventId", 3, "seats", 3))).then(event)
                .then(Decision.callTool("cancel", "api_cancel", Map.of("bookingId", 4))).then(event)
                .then(Decision.checked("holds", new Decision.Check("R3", "3 seats are back", List.of("step-2", "step-4"))))
                .then(seats()).then(report("R3", "step-4", "step-6")).then(Decision.finish("done")));

        assertTrue(r.steps().get(4).outcome().contains("went from 0 to 2 with api_cancel (step-3) of 3 seats"),
                r.steps().get(4).outcome());
        assertEquals(r.foundRequirements(), List.of("R3"));
    }

    @Test(description = "The recorded false finding, through the real loop, app and tools")
    public void theRecordedFalseFindingIsRefused() {
        RunResult r = run("seats-came-back", "booking-rules", EnumSet.of(Defect.OVERBOOK_BY_ONE), new ScriptedModel()
                .then(Decision.callTool("over", "api_book", Map.of("eventId", 3, "seats", 4))).then(seats())
                .then(Decision.callTool("cancel", "api_cancel", Map.of("bookingId", 4))).then(seats())
                .then(report("R3", "step-3", "step-4")).then(Decision.finish("done")));

        assertEquals(r.foundRequirements(), List.of());
        assertTrue(r.rejectedFindings().get(0).contains("went from -1 to 3 with api_cancel (step-3) of 4 seats"),
                r.rejectedFindings().toString());
    }

    @Test(description = "Own bookings are not taken for others': through the real app, right and with the defect")
    public void theToolsTellWhoseBookingItIs() {
        for (boolean defect : new boolean[]{false, true}) {
            RunResult r = run("whose-" + defect, "booking-privacy", defect ? EnumSet.of(Defect.MY_BOOKINGS_ADDS_ONE)
                    : EnumSet.noneOf(Defect.class), new ScriptedModel()
                    .then(Decision.callTool("mine", "api_book", Map.of("eventId", 2, "seats", 1)))
                    .then(Decision.callTool("whose", "db_query", Map.of("sql", "SELECT id, username FROM bookings")))
                    .then(Decision.callTool("own", "api_get_booking", Map.of("bookingId", 4)))
                    .then(Decision.callTool("list", "api_my_bookings", Map.of()))
                    .then(report("R5", "step-2", "step-4")).then(Decision.finish("done")));

            assertEquals(r.foundRequirements(), defect ? List.of("R5") : List.of());
        }
    }

    @DataProvider
    public Object[][] wrongLines() {
        return new Object[][]{
                {"- R3: seats left after api_cancel.", "- R3: seats left after api_book."},
                {"- R3: seats left after api_cancel.", "- R3: seats left following api_cancel."},
                {"another customer's booking in api_my_bookings.", "another customer's booking in db_query."},
        };
    }

    @Test(dataProvider = "wrongLines", description = "A line that would switch the check off fails at once")
    public void aWrongLineIsAnError(String line, String wrong) throws IOException {
        Path folder = Files.createDirectories(Path.of("target", "test-runs", "wrong-reading-rule"));
        Files.copy(Path.of("knowledge", "defect-history.md"), folder.resolve("defect-history.md"), StandardCopyOption.REPLACE_EXISTING);
        String good = Files.readString(Path.of("knowledge", "requirements.md"));
        assertTrue(good.contains(line));
        Files.writeString(folder.resolve("requirements.md"), good.replace(line, wrong));

        expectThrows(IllegalStateException.class, () -> KnowledgeBase.load(folder));
    }

    private static RunResult run(String name, String goal, EnumSet<Defect> defects, ScriptedModel model) {
        try (AgentFixture fixture = new AgentFixture(name, defects)) {
            return fixture.run(AgentFixture.goal(goal), model);
        }
    }

    private static Decision seats() {
        return Decision.callTool("seats", "db_query", Map.of("sql", "SELECT id, seats_left FROM events WHERE id = 3"));
    }

    private static Decision report(String requirement, String... steps) {
        return Decision.report("broken", new Decision.Finding("Broken", requirement, "high", "seen", List.of(steps)));
    }

    private String broken(String requirement) {
        return check.problem(new Decision.Finding("Broken", requirement, "high", "seen", all()), memory);
    }

    private String holds(String requirement) {
        return check.problem(new Decision.Check(requirement, "seen", all()), memory);
    }

    private List<String> all() {
        return memory.steps().stream().map(RunMemory.Step::id).toList();
    }

    private void read(int event, int seats) {
        add("db_query", ToolSpec.Family.DATABASE, Map.of(Readings.KEY, List.of(Readings.of(event, Readings.SEATS, seats))));
    }

    private void change(String tool, int event, int seats) {
        add(tool, ToolSpec.Family.API, Map.of(Readings.CHANGED, String.valueOf(event), Readings.CHANGED_SEATS, seats));
    }

    private void add(String tool, ToolSpec.Family family, Map<String, Object> data) {
        int n = memory.nextNumber();
        memory.add(new RunMemory.Step("step-" + n, n, Decision.callTool("test", tool, Map.of()),
                ToolResult.executed("test", data), family, "test"));
    }
}
