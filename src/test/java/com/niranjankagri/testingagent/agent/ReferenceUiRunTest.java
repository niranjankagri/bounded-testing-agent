package com.niranjankagri.testingagent.agent;

import com.niranjankagri.testingagent.app.Defect;
import com.niranjankagri.testingagent.guardrails.Budget;
import com.niranjankagri.testingagent.planning.RunResult;
import com.niranjankagri.testingagent.reasoning.Decision;
import com.niranjankagri.testingagent.support.AgentFixture;
import com.niranjankagri.testingagent.support.ReferenceTester;
import com.niranjankagri.testingagent.support.ScriptedModel;
import org.testng.annotations.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertTrue;

/**
 * The price-display goal with the reference tester, which needs a browser: R4 on the defect build with
 * a screenshot as evidence, nothing on the hardened build, and the slow page (R6 decoy) never reported.
 */
public class ReferenceUiRunTest {

    private static RunResult run(String name, Set<Defect> defects) {
        try (AgentFixture fixture = new AgentFixture(name, defects)) {
            return fixture.run(AgentFixture.goal("price-display"), ReferenceTester.priceDisplay());
        }
    }

    @Test(description = "price-display on the defect build: R4 only, with a screenshot")
    public void findsStalePrice() throws Exception {
        RunResult r = run("reference-price-defects", EnumSet.allOf(Defect.class));
        assertEquals(r.foundRequirements(), List.of("R4"));
        assertEquals(r.checkedRequirements(), List.of("R6"));
        assertEquals(r.stopReason(), Budget.StopReason.GOAL_REACHED);
        String screenshot = r.steps().get(0).result().artifacts().get(0);
        assertTrue(Files.size(Path.of(screenshot)) > 1000, "screenshot saved: " + screenshot);
    }

    @Test(description = "'R4 holds' is refused while the page and the API differ, also when the stale page is not cited")
    public void holdingPriceIsRefusedOverContradictingReadings() {
        Decision holds = Decision.checked("same", new Decision.Check("R4", "prices match", List.of("step-2", "step-3")));
        ScriptedModel model = new ScriptedModel()
                .then(Decision.callTool("list page", "ui_view_events", Map.of()))
                .then(Decision.callTool("api", "api_list_events", Map.of()))
                .then(Decision.callTool("event page", "ui_view_event", Map.of("eventId", 1)))
                .then(holds)
                .then(Decision.finish("done"));
        RunResult r;
        try (AgentFixture fixture = new AgentFixture("contradiction-price", EnumSet.allOf(Defect.class))) {
            r = fixture.run(AgentFixture.goal("price-display"), model);
        }
        assertEquals(r.checkedRequirements(), List.of());
        assertEquals(r.rejectedFindings(), List.of("R4 holds: your own readings contradict it: event 1 price in cents: "
                + "4500 (step-1 ui_view_events), 5200 (step-2 api_list_events), 5200 (step-3 ui_view_event)"));
    }

    @Test(description = "price-display on the hardened build: nothing, and the slow page is not a finding")
    public void hardenedHasNothing() {
        RunResult r = run("reference-price-hardened", EnumSet.noneOf(Defect.class));
        assertEquals(r.foundRequirements(), List.of());
        assertEquals(r.checkedRequirements(), List.of("R4", "R6"));
        assertEquals(r.stopReason(), Budget.StopReason.GOAL_REACHED);
        assertTrue(r.steps().get(2).outcome().contains("within the 3 s limit"), r.steps().get(2).outcome());
    }
}
