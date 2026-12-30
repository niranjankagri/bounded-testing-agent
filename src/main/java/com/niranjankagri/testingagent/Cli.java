package com.niranjankagri.testingagent;

import com.niranjankagri.testingagent.app.Defect;
import com.niranjankagri.testingagent.app.TicketDeskApp;
import com.niranjankagri.testingagent.context.Goal;
import com.niranjankagri.testingagent.guardrails.ApprovalGate;
import com.niranjankagri.testingagent.guardrails.ToolPermissions;
import com.niranjankagri.testingagent.memory.KnowledgeBase;
import com.niranjankagri.testingagent.planning.AgentRunner;
import com.niranjankagri.testingagent.planning.RunResult;
import com.niranjankagri.testingagent.planning.Scorecard;
import com.niranjankagri.testingagent.reasoning.ModelClient;
import com.niranjankagri.testingagent.reasoning.OllamaClient;
import com.niranjankagri.testingagent.reasoning.RecordedClient;
import com.niranjankagri.testingagent.reasoning.RecordingClient;
import com.niranjankagri.testingagent.tools.TicketDeskTools;
import com.niranjankagri.testingagent.tools.ToolGateway;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Command line ({@code agent.cmd} / {@code agent.sh}):
 * <pre>
 *   run [goal|all] [--build defects|hardened|both|new|third|fourth|fifth|sixth|seventh|<one build>] [--model replay|ollama|record] [--channel mcp|local]
 *   approvals &lt;run folder&gt;
 *   approve &lt;run folder&gt; &lt;id&gt; --by &lt;name&gt;
 *   reject &lt;run folder&gt; &lt;id&gt; --by &lt;name&gt; [--reason &lt;text&gt;]
 *   app [port] [defects]
 * </pre>
 * Ollama settings come from {@code OLLAMA_URL} (default http://localhost:11434) and {@code AGENT_MODEL}
 * (default qwen2.5:14b). {@code run} exits with 1 when a run fails the quality gate.
 */
public final class Cli {

    static final Path GOALS = Path.of("goals");
    static final Path KNOWLEDGE = Path.of("knowledge");
    static final Path RECORDINGS = Path.of("recordings");
    static final Path EXPECTED = Path.of("evals", "expected.json");
    static final Path OUTPUT = Path.of("target", "agent-runs");

    private Cli() {
    }

    public static void main(String[] args) throws IOException {
        if (args.length == 0 || args[0].equals("help")) {
            help();
            return;
        }
        List<String> rest = List.of(args).subList(1, args.length);
        int exit = switch (args[0]) {
            case "run" -> run(rest);
            case "approvals" -> approvals(rest);
            case "approve", "reject" -> decide(args[0].equals("approve"), rest);
            case "app" -> app(rest);
            default -> {
                help();
                yield 2;
            }
        };
        // Javalin, Playwright and the MCP child process leave threads behind; end the JVM explicitly
        System.exit(exit);
    }

    private static int run(List<String> args) throws IOException {
        String goalArg = args.isEmpty() || args.get(0).startsWith("--") ? "all" : args.get(0);
        String buildArg = option(args, "--build", "both");
        String modelArg = option(args, "--model", "replay");
        AgentRunner.Channel channel = AgentRunner.Channel.valueOf(option(args, "--channel", "mcp").toUpperCase(Locale.ROOT));

        List<Goal> goals = new ArrayList<>();
        if (goalArg.equals("all")) {
            try (Stream<Path> files = Files.list(GOALS)) {
                files.filter(f -> f.toString().endsWith(".json")).sorted().forEach(f -> goals.add(Goal.load(f)));
            }
        } else {
            goals.add(Goal.load(GOALS.resolve(goalArg + ".json")));
        }
        List<AgentRunner.Build> builds = switch (buildArg) {
            case "both" -> List.of(AgentRunner.Build.DEFECTS, AgentRunner.Build.HARDENED);
            case "new" -> List.of(AgentRunner.Build.NEW_A, AgentRunner.Build.NEW_B);
            case "third" -> List.of(AgentRunner.Build.NEW_C, AgentRunner.Build.NEW_D);
            case "fourth" -> List.of(AgentRunner.Build.NEW_E, AgentRunner.Build.NEW_F);
            case "fifth" -> List.of(AgentRunner.Build.NEW_G, AgentRunner.Build.NEW_H);
            case "sixth" -> List.of(AgentRunner.Build.NEW_I, AgentRunner.Build.NEW_J);
            case "seventh" -> List.of(AgentRunner.Build.NEW_K, AgentRunner.Build.NEW_L);
            default -> List.of(AgentRunner.Build.valueOf(buildArg.toUpperCase(Locale.ROOT)));
        };

        AgentRunner runner = new AgentRunner(KnowledgeBase.load(KNOWLEDGE), OUTPUT);
        Scorecard scorecard = new Scorecard(EXPECTED);
        List<Scorecard.Score> scores = new ArrayList<>();
        for (AgentRunner.Build build : builds) {
            for (Goal goal : goals) {
                System.out.println("== " + goal.id() + " on the " + build.key() + " build");
                RunResult result = runner.run(goal, build, model(modelArg), channel);
                Scorecard.Score score = scorecard.score(result);
                scores.add(score);
                System.out.println("   found " + score.found() + ", expected " + score.expected() + ", stop "
                        + score.stopReason() + ", " + score.steps() + " steps -> " + (score.passed() ? "pass" : "FAIL"));
            }
        }
        String table = Scorecard.markdown(scores);
        Files.createDirectories(OUTPUT);
        Files.writeString(OUTPUT.resolve("scorecard.md"), "# Agent scorecard (" + modelArg + ")\n\n" + table);
        System.out.println();
        System.out.println(table);
        return scores.stream().allMatch(Scorecard.Score::passed) ? 0 : 1;
    }

    private static ModelClient model(String kind) {
        String url = System.getenv().getOrDefault("OLLAMA_URL", "http://localhost:11434");
        String name = System.getenv().getOrDefault("AGENT_MODEL", "qwen2.5:14b");
        return switch (kind) {
            case "replay" -> new RecordedClient(RECORDINGS);
            case "ollama" -> new OllamaClient(url, name);
            case "record" -> new RecordingClient(new OllamaClient(url, name), RECORDINGS);
            default -> throw new IllegalArgumentException("--model must be replay, ollama or record");
        };
    }

    private static int approvals(List<String> args) {
        ApprovalGate gate = new ApprovalGate(Path.of(args.get(0)).resolve("approvals"), Clock.systemUTC());
        gate.all().forEach(r -> System.out.println(r.id() + "  " + r.status() + "  " + r.tool() + "  " + r.arguments()));
        if (gate.all().isEmpty()) {
            System.out.println("No approval requests.");
        }
        return 0;
    }

    /**
     * A person's decision on a queued call. Approving runs it, once, against a fresh app (the run's app is
     * gone by now; for {@code bug_file} that does not matter: it only writes to the tracker).
     */
    private static int decide(boolean approve, List<String> args) {
        Path runDir = Path.of(args.get(0));
        String id = args.get(1);
        String by = option(args, "--by", null);
        ApprovalGate gate = new ApprovalGate(runDir.resolve("approvals"), Clock.systemUTC());
        if (!approve) {
            System.out.println(gate.decide(id, false, by, option(args, "--reason", "rejected")));
            return 0;
        }
        try (TicketDeskApp app = TicketDeskApp.start(0, runDir.resolve("approval-app.db"), Set.of())) {
            ToolGateway gateway = new ToolGateway(new TicketDeskTools(app.baseUrl(), app.databaseFile(), runDir),
                    new ToolPermissions(Set.of(), 0), gate);
            ApprovalGate.Request done = gateway.executeApproved(id, by);
            System.out.println(done.id() + " approved by " + done.decidedBy() + ": " + done.outcome());
        }
        return 0;
    }

    private static int app(List<String> args) {
        int port = args.isEmpty() ? 7070 : Integer.parseInt(args.get(0));
        Set<Defect> defects = Defect.parse(args.size() > 1 ? args.get(1) : "none");
        TicketDeskApp app = TicketDeskApp.start(port, OUTPUT.resolve("manual").resolve("ticketdesk.db"), defects);
        System.out.println("Ticket Desk on " + app.baseUrl() + " with defects " + defects
                + " (sign in as qa_agent / qa-agent-pass). Ctrl+C stops it.");
        try {
            Thread.currentThread().join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return 0;
    }

    private static String option(List<String> args, String name, String fallback) {
        int i = args.indexOf(name);
        return i >= 0 && i + 1 < args.size() ? args.get(i + 1) : fallback;
    }

    private static void help() {
        System.out.println("""
                Bounded testing agent
                  run [goal|all] [--build defects|hardened|both|new|third|fourth|fifth|sixth|seventh|<one build>] [--model replay|ollama|record] [--channel mcp|local]
                  approvals <run folder>
                  approve <run folder> <id> --by <name>
                  reject <run folder> <id> --by <name> [--reason <text>]
                  app [port] [defects, e.g. all or OVERBOOKING,STALE_PRICE]
                Goals: the .json files in %s""".formatted(GOALS));
    }
}
