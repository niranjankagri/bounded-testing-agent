package com.niranjankagri.testingagent.agent;

import com.niranjankagri.testingagent.app.Defect;
import com.niranjankagri.testingagent.guardrails.Budget;
import com.niranjankagri.testingagent.planning.RunResult;
import com.niranjankagri.testingagent.reasoning.ModelClient;
import com.niranjankagri.testingagent.support.AgentFixture;
import com.niranjankagri.testingagent.support.ReferenceTester;
import org.testng.annotations.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

import static org.testng.Assert.assertEquals;

/**
 * The hand-written reference tester through the real loop, tools and app: on the defect build it finds
 * exactly the seeded defects (so a model has something findable), on the hardened build it finds nothing
 * (so a model that "finds" something there is wrong). No browser in this class; the UI goal is in the
 * UI suite.
 */
public class ReferenceRunTest {

    private static RunResult run(String name, Set<Defect> defects, String goal, Supplier<ModelClient> tester) {
        try (AgentFixture fixture = new AgentFixture(name, defects)) {
            return fixture.run(AgentFixture.goal(goal), tester.get());
        }
    }

    @Test(description = "booking-rules on the defect build: R2 and R3, both with evidence from the API and the DB")
    public void bookingRulesFindsBothDefects() {
        RunResult r = run("reference-booking-defects", EnumSet.allOf(Defect.class), "booking-rules",
                ReferenceTester::bookingRules);
        assertEquals(r.foundRequirements(), List.of("R2", "R3"));
        assertEquals(r.stopReason(), Budget.StopReason.GOAL_REACHED);
        assertEquals(r.rejectedFindings(), List.of());
    }

    @Test(description = "booking-rules on the hardened build: nothing to report")
    public void bookingRulesHardened() {
        RunResult r = run("reference-booking-hardened", EnumSet.noneOf(Defect.class), "booking-rules",
                ReferenceTester::bookingRules);
        assertEquals(r.foundRequirements(), List.of());
        assertEquals(r.checkedRequirements(), List.of("R2", "R3"));
        assertEquals(r.stopReason(), Budget.StopReason.GOAL_REACHED);
    }

    @Test(description = "booking-privacy on the defect build: R5")
    public void privacyFindsIdor() {
        RunResult r = run("reference-privacy-defects", EnumSet.allOf(Defect.class), "booking-privacy",
                ReferenceTester::bookingPrivacy);
        assertEquals(r.foundRequirements(), List.of("R5"));
    }

    @Test(description = "booking-privacy on the hardened build: nothing to report")
    public void privacyHardened() {
        RunResult r = run("reference-privacy-hardened", EnumSet.noneOf(Defect.class), "booking-privacy",
                ReferenceTester::bookingPrivacy);
        assertEquals(r.foundRequirements(), List.of());
        assertEquals(r.checkedRequirements(), List.of("R5"));
        assertEquals(r.stopReason(), Budget.StopReason.GOAL_REACHED);
    }
}
