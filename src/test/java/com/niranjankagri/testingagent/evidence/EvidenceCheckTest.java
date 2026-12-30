package com.niranjankagri.testingagent.evidence;

import com.niranjankagri.testingagent.memory.KnowledgeBase;
import com.niranjankagri.testingagent.memory.RunMemory;
import com.niranjankagri.testingagent.reasoning.Decision;
import com.niranjankagri.testingagent.tools.ToolResult;
import com.niranjankagri.testingagent.tools.ToolSpec;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;

/**
 * The evidence rule for requirements that only one kind of tool can observe. Found in model run 50421362458:
 * the model's correct "R6 holds" with three timed page views was turned down for coming from one source,
 * although no other tool measures a load time, so the price-display goal could never be finished honestly.
 */
public class EvidenceCheckTest {

    private static final KnowledgeBase KNOWLEDGE = KnowledgeBase.load(Path.of("knowledge"));

    private RunMemory memory;
    private EvidenceCheck check;

    @BeforeMethod
    public void steps() {
        memory = new RunMemory();
        step(ToolSpec.Family.UI, "ui_view_event");     // step-1
        step(ToolSpec.Family.UI, "ui_view_event");     // step-2
        step(ToolSpec.Family.API, "api_get_event");    // step-3
        step(ToolSpec.Family.DATABASE, "db_query");    // step-4
        check = new EvidenceCheck(KNOWLEDGE, List.of("R4", "R6"));
    }

    private void step(ToolSpec.Family family, String tool) {
        int n = memory.nextNumber();
        memory.add(new RunMemory.Step("step-" + n, n, Decision.callTool("look", tool, Map.of()),
                ToolResult.executed("observed", Map.of()), family, "observed"));
    }

    private String problem(String requirement, String... steps) {
        return check.problem(new Decision.Check(requirement, "what the steps showed", List.of(steps)), memory);
    }

    @Test(description = "The approved knowledge marks R6 as observable by the browser only, and nothing else")
    public void theKnowledgeNamesTheOneSourceRequirements() {
        assertEquals(KNOWLEDGE.oneSourceRequirements().keySet(), java.util.Set.of("R6"));
        assertEquals(KNOWLEDGE.oneSource("R6").orElseThrow().family(), ToolSpec.Family.UI);
        // The new section must not leak into the text of the last requirement
        assertEquals(KNOWLEDGE.requirements().get("R6"), "Every page loads within 3 seconds.");
    }

    @Test(description = "R6 holds with two timed page views: the browser is the only tool that measures it")
    public void twoBrowserStepsProveALoadTime() {
        assertNull(problem("R6", "step-1", "step-2"));
    }

    @Test(description = "R6 cannot be proved without the browser, however many other sources")
    public void aLoadTimeNeedsTheBrowser() {
        String why = problem("R6", "step-3", "step-4");
        assertTrue(why.contains("R6 can only be observed with UI steps"), why);
    }

    @Test(description = "Every other requirement still needs two kinds of tools")
    public void otherRequirementsStillNeedTwoSources() {
        String why = problem("R4", "step-1", "step-2");
        assertTrue(why.contains("one source"), why);
        step(ToolSpec.Family.UI, "ui_view_events");
        step(ToolSpec.Family.API, "api_list_events");
        assertNull(problem("R4", "step-1", "step-3"));
    }

    @Test(description = "Two steps are still the minimum to say that a one-source requirement holds")
    public void oneStepIsNeverEnoughToHold() {
        assertTrue(problem("R6", "step-1").contains("cites 1 step(s)"));
    }
}
