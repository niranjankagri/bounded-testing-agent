package com.niranjankagri.testingagent.context;

import com.niranjankagri.testingagent.evidence.EvidenceCheck;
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
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Builds the text the model reads at each step from the goal, the approved knowledge, the tools and the run so
 * far. The first part (goal, requirements, history, tools) is the same at
 * every step and is what recordings are tied to ({@link #stableHash()}); the second part is this run's
 * memory and changes every step.
 */
public final class ContextBuilder {

    /** Longest tool summary the model sees; the full result stays in the trace. */
    static final int MAX_SUMMARY = 700;

    /** The question of a judgement step: requirement id, its text, the steps that can be cited. */
    private static final String JUDGEMENT = """
            No tool call this time. Decide about this one requirement from the steps above:
            %1$s: %2$s
            In "reason", first write the values you read, with their step ids, in the order of the steps, and what
            should have happened to them according to %1$s. Then choose:
            - REPORT_FINDING if what you observed breaks %1$s
            - REPORT_CHECKED if what you observed shows that %1$s holds
            - ASK_CLARIFICATION if the steps do not show either; say in "message" what is missing
            Steps you can cite, at least one of each kind: %3$s
            Give your decision as JSON.""";

    /** Heading of the list of what is still open, and the line for a requirement with nothing left to try. */
    private static final String STILL_TO_TRY = "\n# Still to try\n"
            + "Before a requirement can be settled. If your steps already show that it is broken, report that now instead.\n";
    private static final String ALL_TRIED = "everything was tried. Compare what your steps returned with the requirement and report it now: "
            + "REPORT_FINDING if one of them breaks it, REPORT_CHECKED if it holds.";

    /** Sorted keys: a second guarantee, next to the ordered schemas, that the prompt text is the same in every JVM. */
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(tools.jackson.databind.SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .build();

    private final String systemPrompt;
    private final String stablePart;
    private final String stableHash;
    private final List<String> goalRequirements;
    private final KnowledgeBase knowledge;
    private final EvidenceCheck evidence;
    private final int maxSteps;
    private final Set<String> writingTools;

    public ContextBuilder(Goal goal, KnowledgeBase knowledge, List<ToolSpec> tools) {
        this.systemPrompt = resource("/prompts/agent-system.md");
        this.goalRequirements = List.copyOf(goal.requirements());
        this.knowledge = knowledge;
        this.evidence = new EvidenceCheck(knowledge, goal.requirements());
        this.maxSteps = goal.budget().maxSteps();
        this.writingTools = tools.stream().filter(ToolSpec::writes).map(ToolSpec::name).collect(Collectors.toSet());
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
                + new JsonMapper().writeValueAsString(Decision.SCHEMA) + "\n" + JUDGEMENT + "\n" + STILL_TO_TRY + ALL_TRIED + "\n"
                + new JsonMapper().writeValueAsString(Decision.judgementSchema("R", Map.of("KIND", List.of("step"))))).substring(0, 16);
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
        return soFar(memory, stepsLeft).append("\nSteps left: ").append(stepsLeft)
                .append(". Give your next decision as JSON.").toString();
    }

    /**
     * The user message of a judgement step: the same run so far, then one question about one requirement. It names the
     * steps that can be cited, not what they say or which answer is right.
     */
    public String judgementMessage(RunMemory memory, int stepsLeft, String requirement,
                                   Map<ToolSpec.Family, List<String>> citable) {
        return soFar(memory, stepsLeft).append("\n# Judge ").append(requirement).append(" now\n")
                .append(JUDGEMENT.formatted(requirement, knowledge.requirements().get(requirement),
                        citable.entrySet().stream().map(e -> e.getKey() + " " + String.join(", ", e.getValue()))
                                .collect(Collectors.joining("; "))))
                .toString();
    }

    private StringBuilder soFar(RunMemory memory, int stepsLeft) {
        StringBuilder s = new StringBuilder(stablePart);
        s.append("\n# What you have done so far\n");
        if (memory.steps().isEmpty()) {
            s.append("Nothing yet. This is the first step.\n");
        }
        List<RunMemory.Step> steps = memory.steps();
        String lastRepeatOf = null;
        boolean lastResultChanged = false;
        String lastWriteBetween = null;
        for (int i = 0; i < steps.size(); i++) {
            RunMemory.Step step = steps.get(i);
            s.append(step.id()).append(": ").append(step.outcome());
            // Small models tend to redo the goal's first step; say plainly when a call was already made
            // Whether the result is the same too is compared, never assumed: reading the seats again after a
            // cancellation is how a requirement gets checked, and a changed number is the evidence
            RunMemory.Step earlier = lastSameCall(steps, i);
            if (earlier != null) {
                boolean changed = !earlier.outcome().equals(step.outcome());
                // Unchanged data after a data-changing call can be the defect itself, so that is said too
                String write = changed ? null : lastWriteBetween(steps, steps.indexOf(earlier), i);
                s.append(" (same call as ").append(earlier.id())
                        .append(changed ? ", but the result is different now)" : write == null ? ", same result)"
                                : ", same result although " + write + " changed data in between)");
                if (i == steps.size() - 1) {
                    lastRepeatOf = earlier.id();
                    lastResultChanged = changed;
                    lastWriteBetween = write;
                }
            }
            s.append('\n');
        }
        if (lastRepeatOf != null && lastResultChanged) {
            s.append("\nYour last call repeated ").append(lastRepeatOf)
                    .append(" and the result is different now. Compare the two and decide what that says about the goal.\n");
        } else if (lastWriteBetween != null) {
            s.append("\nYour last call repeated ").append(lastRepeatOf).append(" after ").append(lastWriteBetween)
                    .append(" and the result is the same. Decide what that says about the goal.\n");
        } else if (lastRepeatOf != null) {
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
        if (!open.isEmpty()) {
            s.append(STILL_TO_TRY);
            for (String id : open) {
                List<String> toTry = evidence.stillToTry(id, memory);
                s.append("- ").append(id).append(": ").append(toTry.isEmpty() ? ALL_TRIED : String.join("; ", toTry)).append('\n');
            }
        }
        if (!memory.rejected().isEmpty()) {
            s.append("\n# Findings turned down (gather what is missing or drop them)\n");
            memory.rejected().forEach(r -> s.append("- ").append(r).append('\n'));
        }
        if (lastRepeatOf != null || !memory.rejected().isEmpty() || stepsLeft * 2 <= maxSteps) {
            appendCitableSteps(s, open, steps);
        }
        return s;
    }

    /**
     * Lists, for each open requirement, the steps that already meet the evidence rule: two kinds of tool, or two
     * steps of the one kind that can observe it. It says what may be cited, never whether the requirement is
     * broken or holds: judging that is the model's job. Shown from the middle of the run, after a repeated call
     * or after a refused claim, when a small model tends to go on observing instead of reporting.
     */
    private void appendCitableSteps(StringBuilder s, List<String> open, List<RunMemory.Step> steps) {
        Map<ToolSpec.Family, List<String>> byFamily = new EnumMap<>(ToolSpec.Family.class);
        steps.stream().filter(ContextBuilder::executedCall).filter(step -> step.family() != null)
                .forEach(step -> byFamily.computeIfAbsent(step.family(), f -> new ArrayList<>()).add(step.id()));
        StringBuilder lines = new StringBuilder();
        for (String id : open) {
            var one = knowledge.oneSource(id);
            Map<ToolSpec.Family, List<String>> usable = new EnumMap<>(byFamily);
            if (one.isPresent()) {
                usable.keySet().retainAll(List.of(one.get().family()));
            }
            boolean enough = one.isPresent()
                    ? usable.values().stream().anyMatch(ids -> ids.size() >= EvidenceCheck.MIN_STEPS)
                    : usable.size() >= 2;
            if (enough) {
                lines.append("- ").append(id).append(": ").append(usable.entrySet().stream()
                        .map(e -> e.getKey() + " " + String.join(", ", e.getValue()))
                        .collect(Collectors.joining("; "))).append('\n');
            }
        }
        if (!lines.isEmpty()) {
            s.append("\n# Enough kinds of evidence to report\n").append(lines)
                    .append("If these steps settle a requirement, report it now: REPORT_FINDING if it is broken, "
                            + "REPORT_CHECKED if it holds. Cite only steps that show it, at least one of each kind "
                            + "listed. If they do not settle it, make only the call that is missing.\n");
        }
    }

    /** The latest earlier executed step with the same tool and arguments as step {@code i}, or null. */
    private static RunMemory.Step lastSameCall(List<RunMemory.Step> steps, int i) {
        RunMemory.Step step = steps.get(i);
        if (!executedCall(step)) {
            return null;
        }
        for (int j = i - 1; j >= 0; j--) {
            RunMemory.Step before = steps.get(j);
            if (executedCall(before) && before.decision().tool().equals(step.decision().tool())
                    && before.decision().arguments().equals(step.decision().arguments())) {
                return before;
            }
        }
        return null;
    }

    /** The id of the last executed data-changing call between two steps, or null. */
    private String lastWriteBetween(List<RunMemory.Step> steps, int from, int to) {
        for (int j = to - 1; j > from; j--) {
            if (executedCall(steps.get(j)) && writingTools.contains(steps.get(j).decision().tool())) {
                return steps.get(j).id();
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
