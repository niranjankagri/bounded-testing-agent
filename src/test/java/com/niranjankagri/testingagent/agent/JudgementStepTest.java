package com.niranjankagri.testingagent.agent;

import com.niranjankagri.testingagent.app.Defect;
import com.niranjankagri.testingagent.context.Goal;
import com.niranjankagri.testingagent.guardrails.Budget;
import com.niranjankagri.testingagent.planning.RunResult;
import com.niranjankagri.testingagent.reasoning.Decision;
import com.niranjankagri.testingagent.reasoning.ModelClient;
import com.niranjankagri.testingagent.support.AgentFixture;
import com.niranjankagri.testingagent.support.ScriptedModel;
import org.testng.annotations.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;

/**
 * The judgement step. In two of three model runs of 26 Dec 2026 the model overbooked an event, cancelled, had read the
 * seats at every point, and then repeated the same query until the loop guard stopped it, with nothing reported. It is
 * now asked about each open requirement once, in an answer format without tool calls. Only the model is scripted here.
 */
public class JudgementStepTest {

    private static final Decision SEATS = Decision.callTool("seats", "db_query",
            Map.of("sql", "SELECT id, seats_left FROM events WHERE id = 3"));
    private static final Decision R2_BROKEN = finding("R2", "step-1", "step-2");
    private static final Decision R3_BROKEN = finding("R3", "step-2", "step-3", "step-4");

    @Test(description = "The recorded stall: asked about R2 and R3, the model's answers settle the run")
    public void aStalledRunIsAskedToJudge() {
        ScriptedModel model = stalled().then(R2_BROKEN).then(R3_BROKEN);
        RunResult r = run("stalled", EnumSet.allOf(Defect.class), model);

        assertEquals(r.foundRequirements(), List.of("R2", "R3"));
        assertEquals(r.stopReason(), Budget.StopReason.GOAL_REACHED);
        ModelClient.Prompt normal = model.prompts().get(5);
        assertSame(normal.format(), Decision.SCHEMA);
        ModelClient.Prompt first = model.prompts().get(6);
        assertEquals(first.format(), Decision.judgementSchema("R2"));
        assertTrue(first.user().contains("# Judge R2 now"), first.user());
        assertTrue(first.user().contains("Steps you can cite, at least one of each kind: API step-1, step-3; DATABASE step-2"),
                first.user());
        assertEquals(model.prompts().get(7).format(), Decision.judgementSchema("R3"));
        assertEquals(first.stableHash(), normal.stableHash());
    }

    @Test(description = "The question names the requirement and the steps, never which answer is right")
    public void theQuestionIsTheSameOnBothBuilds() {
        String question = null;
        for (Set<Defect> defects : List.of(EnumSet.allOf(Defect.class), EnumSet.of(Defect.CANCEL_KEEPS_SEATS))) {
            ScriptedModel model = stalled().then(R2_BROKEN).then(R3_BROKEN);
            run("neutral-" + defects.size(), defects, model);
            String user = model.prompts().get(6).user();
            String asked = user.substring(user.indexOf("# Judge"));
            question = question == null ? asked : question;
            assertEquals(asked, question);
        }
    }

    @Test(description = "'Cannot tell' leaves that requirement open and goes on with the next one")
    public void cannotTellIsAllowed() {
        RunResult r = run("cannot-tell", EnumSet.allOf(Defect.class),
                stalled().then(Decision.ask("not clear")).then(R3_BROKEN).then(SEATS));

        assertEquals(r.foundRequirements(), List.of("R3"));
        // R2 was asked once; the next stall ends the run as before
        assertEquals(r.stopReason(), Budget.StopReason.REPEATED_CALL);
        assertEquals(r.steps().size(), 6 + 2 + Budget.MAX_SAME_CALL);
    }

    @Test(description = "A tool call instead of an answer never runs")
    public void aToolCallIsNotAnAnswer() {
        Decision book = Decision.callTool("one more", "api_book", Map.of("eventId", 2, "seats", 1));
        RunResult r = run("tool-call", EnumSet.allOf(Defect.class), stalled().then(book).then(R3_BROKEN).then(SEATS));

        assertEquals(r.writes(), 2);
        assertEquals(r.foundRequirements(), List.of("R3"));
        assertTrue(r.steps().get(6).outcome().startsWith("JUDGE R2 -> no usable answer"), r.steps().get(6).outcome());
    }

    @Test(description = "The evidence check judges the answer like any other claim")
    public void unprovedAnswersAreTurnedDown() {
        RunResult r = run("unproved", EnumSet.allOf(Defect.class),
                stalled().then(finding("R2", "step-2", "step-4")).then(R3_BROKEN).then(SEATS));

        assertEquals(r.foundRequirements(), List.of("R3"));
        assertEquals(r.rejectedFindings().size(), 1);
    }

    @Test(description = "A refused answer gets one more question, after the requirement not asked yet, and it can use the reason")
    public void aRefusedAnswerIsAskedOnceMore() {
        ScriptedModel model = stalled().then(finding("R2", "step-2", "step-4")).then(R3_BROKEN).then(R2_BROKEN);
        RunResult r = run("asked-again", EnumSet.allOf(Defect.class), model);

        assertEquals(r.foundRequirements(), List.of("R3", "R2"));
        assertEquals(r.stopReason(), Budget.StopReason.GOAL_REACHED);
        String second = model.prompts().get(8).user();
        assertTrue(second.contains("# Judge R2 now") && second.contains("all evidence comes from one source"), second);
    }

    @Test(description = "Never a third question about the same requirement")
    public void aSecondRefusalIsFinal() {
        Decision oneSource = finding("R2", "step-2", "step-4");
        ScriptedModel model = stalled().then(oneSource).then(R3_BROKEN).then(oneSource).then(SEATS);
        RunResult r = run("refused-twice", EnumSet.allOf(Defect.class), model);

        assertEquals(r.foundRequirements(), List.of("R3"));
        assertEquals(model.prompts().stream().filter(p -> p.user().contains("# Judge R2 now")).count(), 2);
    }

    @Test(description = "Cancelled without reading the seats before it: R3 cannot be judged, so it is not asked")
    public void aRequirementWithoutItsReadingsIsNotAsked() {
        ScriptedModel model = new ScriptedModel()
                .then(Decision.callTool("book", "api_book", Map.of("eventId", 3, "seats", 3)))
                .then(Decision.callTool("cancel", "api_cancel", Map.of("bookingId", 4)))
                .then(SEATS).then(SEATS).then(SEATS)
                .then(Decision.ask("not clear")).then(SEATS);
        run("not-read", EnumSet.noneOf(Defect.class), model);

        assertTrue(model.prompts().stream().anyMatch(p -> p.user().contains("# Judge R2 now")));
        assertFalse(model.prompts().stream().anyMatch(p -> p.user().contains("# Judge R3 now")));
    }

    @Test(description = "The last steps are kept for judging: two open requirements, two steps, and the limit holds")
    public void theLastStepsAreForJudging() {
        ScriptedModel model = new ScriptedModel()
                .then(Decision.callTool("book", "api_book", Map.of("eventId", 3, "seats", 4)))
                .then(SEATS)
                .then(Decision.callTool("cancel", "api_cancel", Map.of("bookingId", 4)))
                .then(SEATS)
                .then(R2_BROKEN).then(R3_BROKEN);
        RunResult r;
        try (AgentFixture fixture = new AgentFixture("judgement-last-steps", EnumSet.allOf(Defect.class))) {
            r = fixture.run(AgentFixture.goal("booking-rules", new Goal.Limits(6, 100000, 600, 4)), model);
        }
        assertEquals(r.steps().size(), 6);
        assertTrue(model.prompts().get(4).user().contains("# Judge R2 now"));
        assertEquals(r.foundRequirements(), List.of("R2", "R3"));
        assertEquals(r.stopReason(), Budget.StopReason.GOAL_REACHED);
    }

    /** Overbooks event 3 (3 seats left), reads, cancels, then reads the same thing three times: six steps. */
    private static ScriptedModel stalled() {
        return new ScriptedModel()
                .then(Decision.callTool("book 4 of 3", "api_book", Map.of("eventId", 3, "seats", 4)))
                .then(SEATS)
                .then(Decision.callTool("cancel", "api_cancel", Map.of("bookingId", 4)))
                .then(SEATS).then(SEATS).then(SEATS);
    }

    private static Decision finding(String requirement, String... steps) {
        return Decision.report("seen", new Decision.Finding("Broken", requirement, "high", "seen", List.of(steps)));
    }

    private static RunResult run(String name, Set<Defect> defects, ScriptedModel model) {
        try (AgentFixture fixture = new AgentFixture("judgement-" + name, defects)) {
            return fixture.run(AgentFixture.goal("booking-rules"), model);
        }
    }
}
