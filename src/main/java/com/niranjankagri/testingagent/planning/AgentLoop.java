package com.niranjankagri.testingagent.planning;

import com.niranjankagri.testingagent.context.ContextBuilder;
import com.niranjankagri.testingagent.context.Goal;
import com.niranjankagri.testingagent.evidence.EvidenceCheck;
import com.niranjankagri.testingagent.guardrails.Budget;
import com.niranjankagri.testingagent.memory.KnowledgeBase;
import com.niranjankagri.testingagent.memory.RunMemory;
import com.niranjankagri.testingagent.observe.TraceWriter;
import com.niranjankagri.testingagent.reasoning.Decision;
import com.niranjankagri.testingagent.reasoning.ModelClient;
import com.niranjankagri.testingagent.tools.ToolChannel;
import com.niranjankagri.testingagent.tools.ToolResult;
import com.niranjankagri.testingagent.tools.ToolSpec;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The agent's loop: decide, act, check, repeat. Each turn of the loop is one step:
 * <ol>
 *   <li>any limit reached? ({@link Budget}) If so, stop and say why.</li>
 *   <li>a model that stalls (the same call again and again) or is about to run out of steps, although its steps can
 *       already prove something, is asked to judge one open requirement, with no tool call in the answer format. Each
 *       requirement is asked about once, and once more when the evidence check turned the answer down, so the model
 *       can use the reason; the answer goes through the same evidence check as any other claim;</li>
 *   <li>context → model → one {@link Decision};</li>
 *   <li>a tool call goes through the tool channel (the tools enforce their own permissions);
 *       a finding or a check goes through the {@link EvidenceCheck}; FINISH or a question ends the run;</li>
 *   <li>the step goes into the run memory and the trace;</li>
 *   <li>once every requirement of the goal is settled (found broken or shown to hold) the run ends:
 *       the goal is done, whether or not the model thinks of saying FINISH.</li>
 * </ol>
 * The loop trusts nothing the model says: tool names, arguments and findings are all checked by code.
 */
public final class AgentLoop {

    private final Goal goal;
    private final KnowledgeBase knowledge;
    private final ToolChannel tools;
    private final ModelClient model;

    public AgentLoop(Goal goal, KnowledgeBase knowledge, ToolChannel tools, ModelClient model) {
        this.goal = goal;
        this.knowledge = knowledge;
        this.tools = tools;
        this.model = model;
    }

    /**
     * Runs the goal to the end.
     *
     * @param runKey recording key ({@code <build>/<goal>})
     * @param build  which build of the app (for the report)
     * @param runDir where the trace goes
     */
    public RunResult run(String runKey, String build, Path runDir) {
        List<ToolSpec> available = tools.tools();
        ContextBuilder context = new ContextBuilder(goal, knowledge, available);
        Budget budget = new Budget(goal.budget());
        EvidenceCheck evidence = new EvidenceCheck(knowledge, goal.requirements());
        RunMemory memory = new RunMemory();
        List<String> approvals = new ArrayList<>();
        long started = System.nanoTime();
        long tokens = 0;
        long modelMillis = 0;
        int blocked = 0;
        int writes = 0;
        Budget.StopReason stop;
        String summary = "";
        Set<String> judged = new HashSet<>();
        Map<String, Integer> asked = new HashMap<>();
        boolean judging = false;

        try (TraceWriter trace = new TraceWriter(runDir.resolve("trace.jsonl"))) {
            while (true) {
                Optional<Budget.StopReason> limit = budget.check(memory, tokens, seconds(started));
                boolean stalled = limit.isPresent() && limit.get() == Budget.StopReason.REPEATED_CALL;
                if (limit.isPresent() && !stalled) {
                    stop = limit.get();
                    break;
                }
                int stepsLeft = goal.budget().maxSteps() - memory.steps().size();
                List<String> askable = goal.requirements().stream()
                        .filter(r -> !memory.covered().contains(r) && !judged.contains(r))
                        .filter(r -> !evidence.citable(r, memory).isEmpty())
                        // A second question never takes the step of a requirement that was not asked yet
                        .sorted(Comparator.comparingInt(r -> asked.getOrDefault(r, 0))).toList();
                // Once asked, the other open requirements follow directly: a stalled model would only stall again
                judging = !askable.isEmpty() && (judging || stalled || stepsLeft <= askable.size());
                if (stalled && !judging) {
                    stop = limit.get();
                    break;
                }
                int number = memory.nextNumber();
                String id = "step-" + number;
                String judge = judging ? askable.get(0) : null;
                if (judging) {
                    judged.add(judge);
                    asked.merge(judge, 1, Integer::sum);
                }
                ModelClient.Reply reply = model.decide(judging
                        ? new ModelClient.Prompt(runKey, number, context.systemPrompt(),
                                context.judgementMessage(memory, stepsLeft, judge, evidence.citable(judge, memory)),
                                context.stableHash(), Decision.judgementSchema(judge))
                        : new ModelClient.Prompt(runKey, number, context.systemPrompt(),
                                context.userMessage(memory, stepsLeft), context.stableHash()));
                tokens += reply.tokens();
                modelMillis += reply.latencyMs();
                Decision d = reply.decision();

                if (judging && !answers(d, judge)) {
                    RunMemory.Step step = new RunMemory.Step(id, number, null, null, null,
                            "JUDGE " + judge + " -> no usable answer, ignored: " + ContextBuilder.clip(reply.raw()));
                    memory.add(step);
                    trace.step(step, reply, 0, "output check");
                    continue;
                }
                if (judging && d.action() == Decision.Action.ASK_CLARIFICATION) {
                    // "Cannot tell" about one requirement does not end the run: the others can still be settled
                    RunMemory.Step step = new RunMemory.Step(id, number, d, null, null, "JUDGE " + judge
                            + " -> cannot tell: " + (d.message() == null ? d.reason() : d.message()));
                    memory.add(step);
                    trace.step(step, reply, 0, "judgement step");
                    continue;
                }
                if (d == null) {
                    RunMemory.Step step = new RunMemory.Step(id, number, null, null, null,
                            "your answer was not a valid decision and was ignored: " + ContextBuilder.clip(reply.raw()));
                    memory.add(step);
                    trace.step(step, reply, 0, "output check");
                    continue;
                }

                switch (d.action()) {
                    case CALL_TOOL -> {
                        long toolStart = System.nanoTime();
                        Optional<ToolSpec> spec = available.stream().filter(t -> t.name().equals(d.tool())).findFirst();
                        ToolResult result = spec.isPresent()
                                ? tools.call(d.tool(), d.arguments())
                                // Never even sent: the tool server would refuse it too
                                : ToolResult.blocked("tool '" + d.tool() + "' is not available in this run");
                        String guardrail = switch (result.verdict()) {
                            case EXECUTED -> "passed";
                            case BLOCKED -> spec.isPresent() ? "tool permissions" : "agent loop";
                            case PENDING_APPROVAL -> "human approval";
                        };
                        if (result.verdict() == ToolResult.Verdict.BLOCKED) {
                            blocked++;
                        }
                        if (result.verdict() == ToolResult.Verdict.PENDING_APPROVAL) {
                            approvals.add(String.valueOf(result.data().get("approval")));
                        }
                        if (result.executed() && spec.get().writes() && !result.refusedByApp()) {
                            writes++;
                        }
                        RunMemory.Step step = new RunMemory.Step(id, number, d, result,
                                result.executed() ? spec.get().family() : null,
                                "CALL " + d.tool() + " " + TraceWriter.redact(d.arguments()) + " -> "
                                        + ContextBuilder.clip(TraceWriter.redact(result.summary())));
                        memory.add(step);
                        trace.step(step, reply, (System.nanoTime() - toolStart) / 1_000_000, guardrail);
                    }
                    case REPORT_FINDING -> {
                        Decision.Finding f = d.finding();
                        String problem = evidence.problem(f, memory);
                        String claim = (judging ? "JUDGE " + judge + " -> " : "") + "REPORT " + f.requirement() + " \"" + f.title() + "\" citing " + f.evidence();
                        RunMemory.Step step;
                        if (problem == null) {
                            step = new RunMemory.Step(id, number, d, null, null, claim + " -> accepted");
                            memory.accept(new RunMemory.AcceptedFinding(id, f));
                        } else {
                            step = new RunMemory.Step(id, number, d, null, null, claim + " -> turned down: " + problem);
                            memory.reject(f.requirement() + " \"" + f.title() + "\": " + problem);
                            askAgain(judge, asked, judged);
                        }
                        memory.add(step);
                        trace.step(step, reply, 0, problem == null ? "evidence check passed" : "evidence check");
                    }
                    case REPORT_CHECKED -> {
                        Decision.Check c = d.check();
                        String problem = evidence.problem(c, memory);
                        String claim = (judging ? "JUDGE " + judge + " -> " : "") + "CHECKED " + c.requirement() + " holds, citing " + c.evidence();
                        RunMemory.Step step;
                        if (problem == null) {
                            step = new RunMemory.Step(id, number, d, null, null, claim + " -> accepted");
                            memory.checked(new RunMemory.CheckedRequirement(id, c));
                        } else {
                            step = new RunMemory.Step(id, number, d, null, null, claim + " -> turned down: " + problem);
                            memory.reject(c.requirement() + " holds: " + problem);
                            askAgain(judge, asked, judged);
                        }
                        memory.add(step);
                        trace.step(step, reply, 0, problem == null ? "evidence check passed" : "evidence check");
                    }
                    case FINISH, ASK_CLARIFICATION -> {
                        boolean finish = d.action() == Decision.Action.FINISH;
                        summary = d.message() == null ? d.reason() : d.message();
                        RunMemory.Step step = new RunMemory.Step(id, number, d, null, null,
                                (finish ? "FINISH: " : "ASK: ") + summary);
                        memory.add(step);
                        trace.step(step, reply, 0, "passed");
                    }
                }
                if (memory.covered().containsAll(goal.requirements())) {
                    if (d.action() != Decision.Action.FINISH) {
                        summary = "Every requirement of the goal is settled: " + settled(memory);
                    }
                    stop = Budget.StopReason.GOAL_REACHED;
                    break;
                }
                if (d.action() == Decision.Action.FINISH) {
                    stop = Budget.StopReason.GOAL_REACHED;
                    break;
                }
                if (d.action() == Decision.Action.ASK_CLARIFICATION) {
                    stop = Budget.StopReason.NEEDS_HUMAN;
                    break;
                }
            }
        }
        return new RunResult(goal.id(), build, model.model(), stop, summary, memory.accepted(), memory.checked(),
                memory.rejected(), memory.steps(), blocked, approvals, tokens, modelMillis, seconds(started), writes,
                runDir);
    }

    /** After a refused judgement: that requirement may be asked about a second time, never a third. */
    private static void askAgain(String judge, Map<String, Integer> asked, Set<String> judged) {
        if (judge != null && asked.get(judge) == 1) {
            judged.remove(judge);
        }
    }

    /** Whether a decision answers a judgement question: a claim about that requirement, or "cannot tell". */
    private static boolean answers(Decision d, String requirement) {
        return d != null && switch (d.action()) {
            case REPORT_FINDING -> requirement.equals(d.finding().requirement());
            case REPORT_CHECKED -> requirement.equals(d.check().requirement());
            case ASK_CLARIFICATION -> true;
            case CALL_TOOL, FINISH -> false;
        };
    }

    private static String settled(RunMemory memory) {
        List<String> parts = new ArrayList<>();
        memory.accepted().forEach(a -> parts.add(a.finding().requirement() + " broken"));
        memory.checked().forEach(c -> parts.add(c.check().requirement() + " holds"));
        return String.join(", ", parts) + ".";
    }

    private static long seconds(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000_000L;
    }
}
