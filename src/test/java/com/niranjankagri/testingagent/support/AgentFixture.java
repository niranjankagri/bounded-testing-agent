package com.niranjankagri.testingagent.support;

import com.niranjankagri.testingagent.app.Defect;
import com.niranjankagri.testingagent.app.TicketDeskApp;
import com.niranjankagri.testingagent.context.Goal;
import com.niranjankagri.testingagent.guardrails.ApprovalGate;
import com.niranjankagri.testingagent.guardrails.ToolPermissions;
import com.niranjankagri.testingagent.memory.KnowledgeBase;
import com.niranjankagri.testingagent.planning.AgentLoop;
import com.niranjankagri.testingagent.planning.RunResult;
import com.niranjankagri.testingagent.reasoning.ModelClient;
import com.niranjankagri.testingagent.tools.LocalToolChannel;
import com.niranjankagri.testingagent.tools.TicketDeskTools;
import com.niranjankagri.testingagent.tools.ToolGateway;

import java.nio.file.Path;
import java.time.Clock;
import java.util.HashSet;
import java.util.Set;

/**
 * Runs the real agent loop against a fresh Ticket Desk with the in-process tool channel: real app, real
 * tools, real guardrails, scripted model. One fixture per run.
 */
public final class AgentFixture implements AutoCloseable {

    public static final KnowledgeBase KNOWLEDGE = KnowledgeBase.load(Path.of("knowledge"));

    private final TicketDeskApp app;
    private final Path runDir;
    private final ApprovalGate approvals;

    /**
     * @param name    folder name under target/test-runs
     * @param defects defects for this app
     */
    public AgentFixture(String name, Set<Defect> defects) {
        this.runDir = Path.of("target", "test-runs", name).toAbsolutePath();
        this.app = TicketDeskApp.start(0, runDir.resolve("ticketdesk.db"), defects);
        this.approvals = new ApprovalGate(runDir.resolve("approvals"), Clock.systemUTC());
        // A run folder is reused by the next run of the same test: clear what an earlier run queued or filed
        deleteFiles("approvals");
        deleteFiles("issues");
    }

    /** Runs a goal with a model against this app. */
    public RunResult run(Goal goal, ModelClient model) {
        ToolGateway gateway = new ToolGateway(new TicketDeskTools(app.baseUrl(), app.databaseFile(), runDir),
                new ToolPermissions(new HashSet<>(goal.allowedTools()), goal.budget().maxWrites()), approvals);
        return new AgentLoop(goal, KNOWLEDGE, new LocalToolChannel(gateway), model).run("test/" + goal.id(), "test", runDir);
    }

    public TicketDeskApp app() {
        return app;
    }

    public Path runDir() {
        return runDir;
    }

    public ApprovalGate approvals() {
        return approvals;
    }

    /** A real goal file with its limits replaced. */
    public static Goal goal(String id, Goal.Limits limits) {
        Goal g = Goal.load(Path.of("goals", id + ".json"));
        return new Goal(g.id(), g.title(), g.objective(), g.requirements(), g.allowedTools(), limits);
    }

    public static Goal goal(String id) {
        return Goal.load(Path.of("goals", id + ".json"));
    }

    private void deleteFiles(String folder) {
        java.io.File[] files = runDir.resolve(folder).toFile().listFiles();
        if (files != null) {
            for (java.io.File f : files) {
                f.delete();
            }
        }
    }

    @Override
    public void close() {
        app.close();
    }
}
