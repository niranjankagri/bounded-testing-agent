package com.niranjankagri.testingagent.context;

import com.niranjankagri.testingagent.memory.KnowledgeBase;
import com.niranjankagri.testingagent.memory.RunMemory;
import com.niranjankagri.testingagent.reasoning.Decision;
import com.niranjankagri.testingagent.tools.ToolResult;
import com.niranjankagri.testingagent.tools.ToolSpec;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/**
 * Builds the text the model reads at each step from the goal, the approved knowledge, the tools and the run so
 * far. The first part (goal, requirements, history, tools) is the same at
 * every step and is what recordings are tied to ({@link #stableHash()}); the second part is this run's
 * memory and changes every step.
 */
public final class ContextBuilder {

    /** Longest tool summary the model sees; the full result stays in the trace. */
    static final int MAX_SUMMARY = 700;

    /** Sorted keys: a second guarantee, next to the ordered schemas, that the prompt text is the same in every JVM. */
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(tools.jackson.databind.SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .build();

    private final String systemPrompt;
    private final String stablePart;
    private final String stableHash;
    private final List<String> goalRequirements;

    public ContextBuilder(Goal goal, KnowledgeBase knowledge, List<ToolSpec> tools) {
        this.systemPrompt = resource("/prompts/agent-system.md");
        this.goalRequirements = List.copyOf(goal.requirements());
        StringBuilder s = new StringBuilder();
        s.append("# Goal: ").append(goal.title()).append('\n').append(goal.objective()).append("\n\n");
        s.append("# Requirements (approved)\n");
        knowledge.requirements().forEach((id, text) -> s.append("- ").append(id).append(": ").append(text).append('\n'));
        if (!knowledge.oneSourceRequirements().isEmpty()) {
            s.append("\nProved by one kind of tool (two steps of that kind are enough):\n");
            knowledge.oneSourceRequirements().forEach((id, one) ->
                    s.append("- ").append(id).append(": ").append(one.family()).append(". ").append(one.why()).append('\n'));
        }
        s.append("\nThis goal covers: ").append(String.join(", ", goal.requirements())).append("\n\n");
        s.append("# Approved history and notes\n").append(knowledge.defectHistory()).append("\n\n");
        s.append("# Tools\n");
        for (ToolSpec t : tools) {
            s.append("- ").append(t.name()).append(": ").append(t.description())
                    .append(" Arguments: ").append(JSON.writeValueAsString(t.inputSchema().get("properties")))
                    .append('\n');
        }
        s.append("\n# Limits\nAt most ").append(goal.budget().maxSteps()).append(" steps and ")
                .append(goal.budget().maxWrites()).append(" data-changing calls.\n");
        this.stablePart = s.toString();
        // The answer format is part of what the model is given: a recording made for another format is stale too
        this.stableHash = sha256(systemPrompt + "\n" + stablePart + "\n"
                + new JsonMapper().writeValueAsString(Decision.SCHEMA)).substring(0, 16);
    }

    public String systemPrompt() {
        return systemPrompt;
    }

    /** Hash of the system prompt, the stable context and the answer format; a recording made for another hash is stale. */
    public String stableHash() {
        return stableHash;
    }

    /** The user message for the next step. */
    public String userMessage(RunMemory memory, int stepsLeft) {
        StringBuilder s = new StringBuilder(stablePart);
        s.append("\n# What you have done so far\n");
        if (memory.steps().isEmpty()) {
            s.append("Nothing yet. This is the first step.\n");
        }
        List<RunMemory.Step> steps = memory.steps();
        String lastRepeatOf = null;
        for (int i = 0; i < steps.size(); i++) {
            RunMemory.Step step = steps.get(i);
            s.append(step.id()).append(": ").append(step.outcome());
            // Small models tend to redo the goal's first step; say plainly when a call was already made
            String earlier = earlierSameCall(steps, i);
            if (earlier != null) {
                s.append(" (same call as ").append(earlier).append(", same result)");
            }
            s.append('\n');
            lastRepeatOf = i == steps.size() - 1 ? earlier : null;
        }
        if (lastRepeatOf != null) {
            s.append("\nYour last call repeated ").append(lastRepeatOf)
                    .append(". Its result is above: use it and go on to the next part of the goal.\n");
        }
        if (!memory.accepted().isEmpty()) {
            s.append("\n# Findings accepted\n");
            memory.accepted().forEach(a -> s.append("- ").append(a.finding().requirement()).append(": ")
                    .append(a.finding().title()).append(" (").append(a.step()).append(")\n"));
        }
        if (!memory.checked().isEmpty()) {
            s.append("\n# Requirements shown to hold\n");
            memory.checked().forEach(c -> s.append("- ").append(c.check().requirement()).append(" (")
                    .append(c.step()).append(")\n"));
        }
        List<String> open = goalRequirements.stream().filter(r -> !memory.covered().contains(r)).toList();
        s.append("\nStill to settle (broken or holding): ").append(open.isEmpty() ? "none" : String.join(", ", open))
                .append(".\n");
        if (!memory.rejected().isEmpty()) {
            s.append("\n# Findings turned down (gather what is missing or drop them)\n");
            memory.rejected().forEach(r -> s.append("- ").append(r).append('\n'));
        }
        s.append("\nSteps left: ").append(stepsLeft).append(". Give your next decision as JSON.");
        return s.toString();
    }

    /** The id of an earlier executed step with the same tool and arguments as step {@code i}, or null. */
    private static String earlierSameCall(List<RunMemory.Step> steps, int i) {
        RunMemory.Step step = steps.get(i);
        if (!executedCall(step)) {
            return null;
        }
        for (int j = 0; j < i; j++) {
            RunMemory.Step before = steps.get(j);
            if (executedCall(before) && before.decision().tool().equals(step.decision().tool())
                    && before.decision().arguments().equals(step.decision().arguments())) {
                return before.id();
            }
        }
        return null;
    }

    private static boolean executedCall(RunMemory.Step step) {
        return step.decision() != null && step.decision().action() == Decision.Action.CALL_TOOL
                && step.result() != null && step.result().verdict() == ToolResult.Verdict.EXECUTED;
    }

    /** Shortens a tool summary for the prompt. */
    public static String clip(String text) {
        return text.length() <= MAX_SUMMARY ? text : text.substring(0, MAX_SUMMARY) + " ...(cut)";
    }

    private static String resource(String path) {
        try (InputStream in = ContextBuilder.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("missing resource " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
