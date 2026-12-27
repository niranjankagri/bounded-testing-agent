package com.niranjankagri.testingagent.evidence;

import com.niranjankagri.testingagent.memory.KnowledgeBase;
import com.niranjankagri.testingagent.memory.RunMemory;
import com.niranjankagri.testingagent.reasoning.Decision;
import com.niranjankagri.testingagent.tools.Readings;
import com.niranjankagri.testingagent.tools.ToolResult;
import com.niranjankagri.testingagent.tools.ToolSpec;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNull;

/**
 * "Event page 3 loads too slowly" after 1528 ms, with a limit of 3 seconds. In model run 52067445188 (27 Dec 2026) the
 * model wrote the number down, said that it exceeds the limit, and the evidence check accepted the false finding.
 */
public class LimitTest {

    private final EvidenceCheck check = new EvidenceCheck(KnowledgeBase.load(Path.of("knowledge")), List.of("R4", "R6"));
    private RunMemory memory;

    @BeforeMethod
    public void newRun() {
        memory = new RunMemory();
    }

    @Test(description = "The recorded false finding: the refusal names the limit and what was measured")
    public void aPageWithinTheLimitIsNoFinding() {
        loaded(3, 1528);
        loaded(1, 27);

        assertEquals(broken("step-1", "step-2"), "no reading is over the limit of 3000: load time in ms 1528 (step-1), 27 (step-2)");
        assertNull(holds());
    }

    @Test(description = "Exactly 3000 ms is within 3 seconds, 3001 is not")
    public void theLimitItselfIsAllowed() {
        loaded(1, 3000);
        loaded(3, 3000);
        assertEquals(broken("step-1", "step-2"), "no reading is over the limit of 3000: load time in ms 3000 (step-1), 3000 (step-2)");
        assertNull(holds());

        loaded(3, 3001);
        assertNull(broken("step-1", "step-2"));
        assertEquals(holds(), "your own readings contradict it: load time in ms over the limit of 3000: 3001 (step-3)");
    }

    @Test(description = "Browser steps that measured nothing prove no slow page")
    public void withoutAMeasurementNothingIsTooSlow() {
        step(1, Readings.of(1, Readings.PRICE, 5200));
        step(1, Readings.of(1, Readings.PRICE, 5200));

        assertEquals(broken("step-1", "step-2"), "no load time in ms was read in this run");
    }

    @Test(description = "One measurement over the limit proves it: all six model runs of 27 Dec cited one and were refused")
    public void oneReadingOverTheLimitIsEnough() {
        loaded(3, 3526);
        loaded(1, 34);

        assertNull(broken("step-1"));
        assertEquals(broken("step-2"), "cites 1 step(s); at least 2 are needed", "the page within the limit proves nothing");
        assertEquals(broken(), "cites 0 step(s); at least 2 are needed");
    }

    @Test(description = "One step stays too few when it is within the limit, and for saying that the limit holds")
    public void oneReadingWithinTheLimitIsNot() {
        loaded(3, 3000);

        assertEquals(broken("step-1"), "cites 1 step(s); at least 2 are needed");
        assertEquals(check.problem(new Decision.Check("R6", "fast", List.of("step-1")), memory),
                "cites 1 step(s); at least 2 are needed");
    }

    @Test(description = "A requirement without a limit is judged as before")
    public void otherRequirementsAreNotAffected() {
        loaded(3, 1528);
        memory.add(new RunMemory.Step("step-2", 2, Decision.callTool("read", "api_list_events", Map.of()),
                ToolResult.executed("read", Map.of()), ToolSpec.Family.API, "read"));

        assertNull(check.problem(new Decision.Finding("Old price", "R4", "high", "seen", List.of("step-1", "step-2")), memory));
    }

    private String broken(String... steps) {
        return check.problem(new Decision.Finding("Too slow", "R6", "high", "seen", List.of(steps)), memory);
    }

    private String holds() {
        return check.problem(new Decision.Check("R6", "fast enough", List.of("step-1", "step-2")), memory);
    }

    private void loaded(int event, int millis) {
        step(event, Readings.of(event, Readings.LOAD_TIME, millis));
    }

    private void step(int event, Map<String, Object> reading) {
        int n = memory.nextNumber();
        memory.add(new RunMemory.Step("step-" + n, n, Decision.callTool("read", "ui_view_event", Map.of("eventId", event)),
                ToolResult.executed("read", Map.of(Readings.KEY, List.of(reading))), ToolSpec.Family.UI, "read"));
    }
}
