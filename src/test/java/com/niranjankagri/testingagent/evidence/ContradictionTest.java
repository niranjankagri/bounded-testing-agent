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
 * "R4 holds" while the run itself read two prices. In six model runs out of six (25 and 26 Dec 2026) the model read
 * 4500 cents on the events page and 5200 from the API, and the evidence check accepted its claim that they match.
 */
public class ContradictionTest {

    private static final KnowledgeBase KNOWLEDGE = KnowledgeBase.load(Path.of("knowledge"));

    private final EvidenceCheck check = new EvidenceCheck(KNOWLEDGE, List.of("R4", "R6"));
    private RunMemory memory;

    @BeforeMethod
    public void newRun() {
        memory = new RunMemory();
    }

    @Test(description = "The refusal names the value, the readings and their steps")
    public void differingPricesRefuseTheClaim() {
        read("ui_view_events", ToolSpec.Family.UI, 1, 4500);
        read("api_list_events", ToolSpec.Family.API, 1, 5200);

        assertEquals(holds("R4", "step-1", "step-2"), "your own readings contradict it: event 1 price in cents: "
                + "4500 (step-1 ui_view_events), 5200 (step-2 api_list_events)");
    }

    @Test(description = "Leaving the differing step out of the evidence does not help")
    public void anUncitedReadingCountsToo() {
        read("ui_view_events", ToolSpec.Family.UI, 1, 4500);
        read("api_list_events", ToolSpec.Family.API, 1, 5200);
        read("ui_view_event", ToolSpec.Family.UI, 1, 5200);

        assertEquals(holds("R4", "step-2", "step-3").substring(0, 32), "your own readings contradict it:");
    }

    @Test(description = "Equal prices, and different prices of different events, are no contradiction")
    public void agreeingReadingsAreAccepted() {
        read("ui_view_events", ToolSpec.Family.UI, 1, 5200);
        read("api_list_events", ToolSpec.Family.API, 1, 5200);
        read("ui_view_event", ToolSpec.Family.UI, 1, 5200);
        read("ui_view_event", ToolSpec.Family.UI, 2, 2500);

        assertNull(holds("R4", "step-1", "step-2"));
    }

    @Test(description = "A price that changed during the run: reading the page again clears it up")
    public void theLatestReadingPerToolCounts() {
        read("ui_view_events", ToolSpec.Family.UI, 1, 4500);
        read("api_list_events", ToolSpec.Family.API, 1, 5200);
        read("ui_view_events", ToolSpec.Family.UI, 1, 5200);
        read("ui_view_event", ToolSpec.Family.UI, 1, 5200);

        assertNull(holds("R4", "step-2", "step-3"));
    }

    @Test(description = "Only the requirement about the price is affected: R6 is about time")
    public void otherRequirementsAreNotAffected() {
        read("ui_view_events", ToolSpec.Family.UI, 1, 4500);
        read("ui_view_event", ToolSpec.Family.UI, 1, 5200);

        assertNull(holds("R6", "step-1", "step-2"));
    }

    @Test(description = "Reporting R4 as broken is judged as before: the difference is its evidence")
    public void aFindingIsNotAffected() {
        read("ui_view_events", ToolSpec.Family.UI, 1, 4500);
        read("api_list_events", ToolSpec.Family.API, 1, 5200);

        assertNull(check.problem(new Decision.Finding("Old price", "R4", "high", "4500 against 5200",
                List.of("step-1", "step-2")), memory));
    }

    private String holds(String requirement, String... steps) {
        return check.problem(new Decision.Check(requirement, "matches", List.of(steps)), memory);
    }

    private void read(String tool, ToolSpec.Family family, int event, int cents) {
        int n = memory.nextNumber();
        memory.add(new RunMemory.Step("step-" + n, n, Decision.callTool("read", tool,
                tool.equals("ui_view_event") ? Map.of("eventId", event) : Map.of()),
                ToolResult.executed("read", Map.of(Readings.KEY, List.of(Readings.of(event, Readings.PRICE, cents)))),
                family, "read"));
    }
}
