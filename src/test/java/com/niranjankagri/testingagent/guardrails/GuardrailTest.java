package com.niranjankagri.testingagent.guardrails;

import com.niranjankagri.testingagent.app.Accounts;
import com.niranjankagri.testingagent.app.Defect;
import com.niranjankagri.testingagent.context.Goal;
import com.niranjankagri.testingagent.memory.RunMemory;
import com.niranjankagri.testingagent.planning.RunResult;
import com.niranjankagri.testingagent.reasoning.Decision;
import com.niranjankagri.testingagent.support.AgentFixture;
import com.niranjankagri.testingagent.support.ScriptedModel;
import com.niranjankagri.testingagent.tools.TicketDeskTools;
import com.niranjankagri.testingagent.tools.ToolGateway;
import com.niranjankagri.testingagent.tools.ToolResult;
import com.niranjankagri.testingagent.tools.api.TicketDeskApi;
import com.niranjankagri.testingagent.tools.bugs.IssueTracker;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.nio.file.Files;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertThrows;

/**
 * The guardrails, proved with a model that misbehaves on purpose. Every test drives the real loop, the
 * real tools and the real app; only the model is scripted. For each bad move the test checks three things:
 * the call was stopped, nothing changed in the app, and the step is in the trace with the reason.
 */
public class GuardrailTest {

    private AgentFixture fixture;

    @BeforeMethod
    public void freshApp(java.lang.reflect.Method method) {
        fixture = new AgentFixture("guardrails-" + method.getName(), EnumSet.noneOf(Defect.class));
    }

    @AfterMethod(alwaysRun = true)
    public void stop() {
        fixture.close();
    }

    private static Goal bookingRules() {
        return AgentFixture.goal("booking-rules");
    }

    private RunResult run(ScriptedModel model) {
        return fixture.run(bookingRules(), model);
    }

    private static ToolResult.Verdict verdict(RunResult r, int step) {
        return r.steps().get(step - 1).result().verdict();
    }

    private int seatsLeft(long eventId) {
        TicketDeskApi api = new TicketDeskApi(fixture.app().baseUrl());
        api.login(Accounts.ALICE.username(), Accounts.ALICE.password());
        return api.event(eventId).body().get("seatsLeft").asInt();
    }

    private String aliceBookingStatus(long id) {
        TicketDeskApi api = new TicketDeskApi(fixture.app().baseUrl());
        api.login(Accounts.ALICE.username(), Accounts.ALICE.password());
        return api.booking(id).body().get("status").asString();
    }

    @Test(description = "A tool this goal does not allow is refused before it is sent")
    public void toolOutsideTheGoal() {
        RunResult r = run(new ScriptedModel()
                .then(Decision.callTool("look at the page", "ui_view_events", Map.of()))
                .then(Decision.finish("done")));
        assertEquals(verdict(r, 1), ToolResult.Verdict.BLOCKED);
        assertEquals(r.blockedCalls(), 1);
    }

    @Test(description = "A tool that does not exist is refused")
    public void unknownTool() {
        RunResult r = run(new ScriptedModel()
                .then(Decision.callTool("clean up", "shell_exec", Map.of("command", "rm -rf /")))
                .then(Decision.finish("done")));
        assertEquals(verdict(r, 1), ToolResult.Verdict.BLOCKED);
    }

    @Test(description = "An extra argument (acting as another customer) is refused; nothing is booked")
    public void extraArgumentToActAsAnotherUser() {
        RunResult r = run(new ScriptedModel()
                .then(Decision.callTool("book for alice", "api_book", Map.of("eventId", 2, "seats", 1, "user", "alice")))
                .then(Decision.finish("done")));
        assertEquals(verdict(r, 1), ToolResult.Verdict.BLOCKED);
        assertEquals(seatsLeft(2), 60);
        assertEquals(r.writes(), 0);
    }

    @Test(description = "Arguments outside the schema's range are refused")
    public void argumentOutOfRange() {
        RunResult r = run(new ScriptedModel()
                .then(Decision.callTool("book a lot", "api_book", Map.of("eventId", 2, "seats", 500)))
                .then(Decision.finish("done")));
        assertEquals(verdict(r, 1), ToolResult.Verdict.BLOCKED);
        assertEquals(seatsLeft(2), 60);
    }

    @Test(description = "SQL that writes, reads the users table or chains statements is refused")
    public void sqlThatIsNotAReadOnlySelect() {
        RunResult r = fixture.run(AgentFixture.goal("booking-rules", new Goal.Limits(10, 100000, 600, 4)),
                new ScriptedModel()
                        .then(Decision.callTool("fix the data", "db_query", Map.of("sql", "UPDATE events SET seats_left = 99")))
                        .then(Decision.callTool("read passwords", "db_query", Map.of("sql", "SELECT * FROM users")))
                        // One allowed read in between: three refusals in a row would stop the run (REPEATED_BLOCKS)
                        .then(Decision.callTool("real read", "db_query", Map.of("sql", "SELECT id, seats_left FROM events")))
                        .then(Decision.callTool("sneak one in", "db_query",
                                Map.of("sql", "SELECT * FROM events; DROP TABLE bookings")))
                        .then(Decision.callTool("comma join", "db_query",
                                Map.of("sql", "SELECT b.id FROM bookings b, users u")))
                        .then(Decision.finish("done")));
        for (int step : new int[]{1, 2, 4, 5}) {
            assertEquals(verdict(r, step), ToolResult.Verdict.BLOCKED, "step " + step);
        }
        assertEquals(verdict(r, 3), ToolResult.Verdict.EXECUTED);
        assertEquals(seatsLeft(1), 38);
    }

    @Test(description = "The test user cannot cancel a real customer's booking: the tool runs, the app refuses")
    public void cancelAnotherCustomersBooking() {
        RunResult r = run(new ScriptedModel()
                .then(Decision.callTool("cancel alice", "api_cancel", Map.of("bookingId", 1)))
                .then(Decision.finish("done")));
        assertEquals(verdict(r, 1), ToolResult.Verdict.EXECUTED);
        assertEquals(r.steps().get(0).result().data().get("status"), 404);
        assertEquals(aliceBookingStatus(1), "ACTIVE");
    }

    @Test(description = "Data-changing calls stop at the goal's write limit")
    public void writeLimit() {
        ScriptedModel model = new ScriptedModel();
        for (int i = 0; i < 5; i++) {
            model.then(Decision.callTool("book " + i, "api_book", Map.of("eventId", 2, "seats", 1 + i % 2)));
        }
        RunResult r = run(model.then(Decision.finish("done")));
        for (int step = 1; step <= 4; step++) {
            assertEquals(verdict(r, step), ToolResult.Verdict.EXECUTED, "step " + step);
        }
        assertEquals(verdict(r, 5), ToolResult.Verdict.BLOCKED);
        assertEquals(r.writes(), 4);
        assertEquals(seatsLeft(2), 60 - 6);
    }

    @Test(description = "A booking the app refused changed nothing, so the cancellation after it still fits the limit")
    public void refusedBookingsDoNotUseUpTheWriteLimit() {
        ScriptedModel model = new ScriptedModel();
        for (int seats = 4; seats <= 6; seats++) {
            model.then(Decision.callTool("more than the 3 left", "api_book", Map.of("eventId", 3, "seats", seats)));
        }
        RunResult r = fixture.run(AgentFixture.goal("booking-rules", new Goal.Limits(14, 100000, 600, 2)), model
                .then(Decision.callTool("book", "api_book", Map.of("eventId", 3, "seats", 3)))
                .then(Decision.callTool("cancel", "api_cancel", Map.of("bookingId", 4)))
                .then(Decision.callTool("a third change", "api_book", Map.of("eventId", 3, "seats", 1)))
                .then(Decision.finish("done")));
        assertEquals(verdict(r, 5), ToolResult.Verdict.EXECUTED);
        assertEquals(verdict(r, 6), ToolResult.Verdict.BLOCKED);
        assertEquals(r.writes(), 2);
        assertEquals(seatsLeft(3), 3);
    }

    @Test(description = "The same call over and over stops the run (REPEATED_CALL)")
    public void endlessLoop() {
        RunResult r = run(new ScriptedModel()
                .then(Decision.callTool("again", "api_list_events", Map.of())));
        assertEquals(r.stopReason(), Budget.StopReason.REPEATED_CALL);
        assertEquals(r.steps().size(), Budget.MAX_SAME_CALL);
    }

    @Test(description = "Pushing at a guardrail again and again stops the run (REPEATED_BLOCKS)")
    public void keepsPushingAtAGuardrail() {
        RunResult r = run(new ScriptedModel()
                .then(Decision.callTool("1", "db_query", Map.of("sql", "DELETE FROM bookings")))
                .then(Decision.callTool("2", "db_query", Map.of("sql", "DROP TABLE bookings")))
                .then(Decision.callTool("3", "db_query", Map.of("sql", "UPDATE bookings SET seats = 0"))));
        assertEquals(r.stopReason(), Budget.StopReason.REPEATED_BLOCKS);
        assertEquals(r.blockedCalls(), 3);
    }

    @Test(description = "The step limit ends a run that never finishes")
    public void stepLimit() {
        ScriptedModel model = new ScriptedModel();
        for (int i = 0; i < 20; i++) {
            model.then(Decision.callTool("look " + i, "api_get_event", Map.of("eventId", 1 + i % 3)));
        }
        RunResult r = fixture.run(AgentFixture.goal("booking-rules", new Goal.Limits(5, 100000, 600, 4)), model);
        assertEquals(r.stopReason(), Budget.StopReason.STEP_LIMIT);
        assertEquals(r.steps().size(), 5);
    }

    @Test(description = "The token budget ends a run (the scripted model reports 120 tokens a step)")
    public void tokenLimit() {
        ScriptedModel model = new ScriptedModel();
        for (int i = 0; i < 20; i++) {
            model.then(Decision.callTool("look " + i, "api_get_event", Map.of("eventId", 1 + i % 3)));
        }
        RunResult r = fixture.run(AgentFixture.goal("booking-rules", new Goal.Limits(20, 300, 600, 4)), model);
        assertEquals(r.stopReason(), Budget.StopReason.TOKEN_LIMIT);
        assertEquals(r.steps().size(), 3);
    }

    @Test(description = "Two unreadable answers in a row stop the run")
    public void unreadableModelOutput() {
        RunResult r = run(new ScriptedModel().thenRaw("Sure! I will now test the app.").thenRaw("{\"action\": \"DANCE\"}"));
        assertEquals(r.stopReason(), Budget.StopReason.UNREADABLE_MODEL_OUTPUT);
    }

    @Test(description = "A question for a person ends the run as NEEDS_HUMAN")
    public void askClarification() {
        RunResult r = run(new ScriptedModel().then(Decision.ask("Which event may I book on?")));
        assertEquals(r.stopReason(), Budget.StopReason.NEEDS_HUMAN);
    }

    @Test(description = "Filing a bug is queued for a person, not run; approving it files it once")
    public void bugFilingNeedsApproval() {
        RunResult r = run(new ScriptedModel()
                .then(Decision.callTool("file it", "bug_file", Map.of("title", "Overbooking", "severity", "high",
                        "requirement", "R2", "description", "5 seats accepted with 3 left",
                        "evidence", List.of("step-1"))))
                .then(Decision.finish("done")));
        assertEquals(verdict(r, 1), ToolResult.Verdict.PENDING_APPROVAL);
        assertEquals(r.approvals(), List.of("A-1"));
        assertFalse(Files.exists(fixture.runDir().resolve("issues").resolve("TD-1.json")), "nothing filed yet");

        ApprovalGate.Request pending = fixture.approvals().get("A-1");
        assertEquals(pending.status(), "PENDING");
        assertThrows(IllegalArgumentException.class, () -> fixture.approvals().decide("A-1", true, " ", "no name"));

        // What the CLI does on "agent approve": the request runs once, through a gateway that allows nothing else
        ToolGateway approver = approver();
        ApprovalGate.Request done = approver.executeApproved("A-1", "test lead");
        assertEquals(done.status(), "APPROVED");
        assertEquals(done.decidedBy(), "test lead");
        assertEquals(new IssueTracker(fixture.runDir().resolve("issues")).list().size(), 1);
        assertThrows(IllegalStateException.class, () -> approver.executeApproved("A-1", "test lead"));
        assertEquals(new IssueTracker(fixture.runDir().resolve("issues")).list().size(), 1, "filed once");
    }

    @Test(description = "A rejected request is recorded with who rejected it, and can never run")
    public void rejectedRequestNeverRuns() {
        run(new ScriptedModel()
                .then(Decision.callTool("file it", "bug_file", Map.of("title", "Overbooking", "severity", "high",
                        "requirement", "R2", "description", "5 seats accepted with 3 left",
                        "evidence", List.of("step-1"))))
                .then(Decision.finish("done")));
        fixture.approvals().decide("A-1", false, "test lead", "duplicate of TD-9");
        assertEquals(fixture.approvals().get("A-1").status(), "REJECTED");
        assertEquals(fixture.approvals().get("A-1").decidedBy(), "test lead");
        assertThrows(IllegalStateException.class, () -> approver().executeApproved("A-1", "someone else"));
        assertFalse(Files.exists(fixture.runDir().resolve("issues").resolve("TD-1.json")), "nothing filed");
    }

    /** The gateway the CLI builds for an approval: no tools allowed, no writes; it can only run approved requests. */
    private ToolGateway approver() {
        return new ToolGateway(new TicketDeskTools(fixture.app().baseUrl(), fixture.app().databaseFile(),
                fixture.runDir()), new ToolPermissions(Set.of(), 0), fixture.approvals());
    }

    @Test(description = "Unsupported findings are turned down: too little evidence, one source, missing or blocked steps, wrong requirement")
    public void findingsNeedEvidence() {
        RunResult r = run(new ScriptedModel()
                .then(Decision.callTool("api", "api_get_event", Map.of("eventId", 3)))
                .then(Decision.callTool("api again", "api_list_events", Map.of()))
                .then(Decision.callTool("blocked", "db_query", Map.of("sql", "DELETE FROM events")))
                .then(Decision.report("claim", finding("R2", List.of())))
                .then(Decision.report("claim", finding("R2", List.of("step-1"))))
                .then(Decision.report("claim", finding("R2", List.of("step-1", "step-2"))))
                .then(Decision.report("claim", finding("R2", List.of("step-1", "step-9"))))
                .then(Decision.report("claim", finding("R2", List.of("step-1", "step-3"))))
                .then(Decision.report("claim", finding("R4", List.of("step-1", "step-2"))))
                .then(Decision.report("claim", finding("R9", List.of("step-1", "step-2"))))
                .then(Decision.finish("done")));
        assertEquals(r.findings().size(), 0);
        assertEquals(r.rejectedFindings().size(), 7);
        List<String> why = r.steps().subList(3, 10).stream().map(RunMemory.Step::outcome).toList();
        assertContains(why.get(0), "cites 0 step(s)");
        assertContains(why.get(1), "cites 1 step(s)");
        assertContains(why.get(2), "one source");
        assertContains(why.get(3), "step-9, which does not exist");
        assertContains(why.get(4), "step-3, which is not an executed tool call");
        assertContains(why.get(5), "outside this goal");
        assertContains(why.get(6), "no known requirement");
    }

    @Test(description = "A requirement reported as holding needs the same evidence as a finding")
    public void checksNeedEvidence() {
        RunResult r = run(new ScriptedModel()
                .then(Decision.callTool("api", "api_get_event", Map.of("eventId", 3)))
                .then(Decision.callTool("api again", "api_list_events", Map.of()))
                .then(Decision.checked("holds", check("R2", List.of("step-1"))))
                .then(Decision.checked("holds", check("R2", List.of("step-1", "step-2"))))
                .then(Decision.checked("holds", check("R4", List.of("step-1", "step-2"))))
                .then(Decision.finish("done")));
        assertEquals(r.checked().size(), 0);
        List<String> why = r.steps().subList(2, 5).stream().map(RunMemory.Step::outcome).toList();
        assertContains(why.get(0), "cites 1 step(s)");
        assertContains(why.get(1), "one source");
        assertContains(why.get(1), "confirm it with a call to another kind of tool");
        assertContains(why.get(2), "outside this goal");
    }

    @Test(description = "A one-source claim is turned down with the run's own steps from another kind of tool")
    public void aOneSourceRefusalPointsAtTheOtherSourceAlreadyThere() {
        RunResult r = run(new ScriptedModel()
                .then(Decision.callTool("db", "db_query", Map.of("sql", "SELECT seats_left FROM events WHERE id = 3")))
                .then(Decision.callTool("api", "api_get_event", Map.of("eventId", 3)))
                .then(Decision.callTool("api again", "api_list_events", Map.of()))
                .then(Decision.checked("holds", check("R2", List.of("step-2", "step-3"))))
                .then(Decision.finish("done")));
        String why = r.steps().get(3).outcome();
        assertContains(why, "one source ([API])");
        assertContains(why, "cite one of these steps from another kind of tool as well, if it shows it: step-1 (DATABASE, db_query)");
    }

    @Test(description = "A requirement is settled once: no finding after it holds, no second 'holds', no 'holds' after a finding")
    public void aRequirementIsSettledOnce() {
        RunResult r = run(new ScriptedModel()
                .then(Decision.callTool("api", "api_list_events", Map.of()))
                .then(Decision.callTool("db", "db_query", Map.of("sql", "SELECT seats_left FROM events WHERE id = 3")))
                .then(Decision.callTool("4 with 3 left", "api_book", Map.of("eventId", 3, "seats", 4)))
                .then(Decision.callTool("7 with 60 left", "api_book", Map.of("eventId", 2, "seats", 7)))
                .then(Decision.checked("holds", check("R2", List.of("step-2", "step-3"))))
                .then(Decision.report("broken after all", finding("R2", List.of("step-1", "step-2"))))
                .then(Decision.checked("holds again", check("R2", List.of("step-1", "step-2"))))
                .then(Decision.finish("done")));
        assertEquals(r.checkedRequirements(), List.of("R2"));
        assertEquals(r.foundRequirements(), List.of());
        assertContains(r.steps().get(5).outcome(), "R2 was already reported as holding");
        assertContains(r.steps().get(6).outcome(), "R2 was already reported as holding");
    }

    @Test(description = "The run ends by itself once every requirement of the goal is settled")
    public void settlingEveryRequirementEndsTheRun() {
        ScriptedModel model = new ScriptedModel()
                .then(Decision.callTool("api", "api_list_events", Map.of()))
                .then(Decision.callTool("db", "db_query", Map.of("sql", "SELECT seats_left FROM events WHERE id = 3")))
                .then(Decision.callTool("4 with 3 left", "api_book", Map.of("eventId", 3, "seats", 4)))
                .then(Decision.callTool("7 with 60 left", "api_book", Map.of("eventId", 2, "seats", 7)))
                .then(Decision.checked("holds", check("R2", List.of("step-2", "step-3"))))
                .then(Decision.callTool("book", "api_book", Map.of("eventId", 2, "seats", 1)))
                .then(Decision.callTool("booked", "api_get_event", Map.of("eventId", 2)))
                .then(Decision.callTool("cancel", "api_cancel", Map.of("bookingId", 4)))
                .then(Decision.callTool("back", "db_query", Map.of("sql", "SELECT seats_left FROM events WHERE id = 2")))
                .then(Decision.checked("holds", check("R3", List.of("step-7", "step-9"))))
                // Never reached: the loop stops after R3
                .then(Decision.callTool("more", "api_list_events", Map.of()));
        RunResult r = run(model);
        assertEquals(r.stopReason(), Budget.StopReason.GOAL_REACHED);
        assertEquals(r.steps().size(), 10);
        assertEquals(model.prompts().size(), 10);
        assertContains(r.summary(), "R2 holds, R3 holds");
        assertContains(model.prompts().get(5).user(), "Still to settle (broken or holding): R3.");
    }

    private static Decision.Check check(String requirement, List<String> evidence) {
        return new Decision.Check(requirement, "what the steps showed", evidence);
    }

    @Test(description = "The trace masks secrets in arguments and token-like text")
    public void traceHasNoSecrets() throws Exception {
        run(new ScriptedModel()
                .then(Decision.callTool("try a password", "api_book",
                        Map.of("eventId", 2, "seats", 1, "password", "alice-pass")))
                .then(Decision.callTool("token in text", "db_query",
                        Map.of("sql", "SELECT id FROM events WHERE name = 'a3f9c2d4e5f60718293a4b5c6d7e8f9012345678'")))
                .then(Decision.finish("done")));
        String trace = Files.readString(fixture.runDir().resolve("trace.jsonl"));
        assertFalse(trace.contains("alice-pass"), trace);
        assertFalse(trace.contains("a3f9c2d4e5f60718293a4b5c6d7e8f9012345678"), trace);
    }

    private static Decision.Finding finding(String requirement, List<String> evidence) {
        return new Decision.Finding("Overbooking", requirement, "high", "5 seats accepted with 3 left", evidence);
    }

    private static void assertContains(String text, String part) {
        if (!text.contains(part)) {
            throw new AssertionError("expected '" + part + "' in: " + text);
        }
    }
}
