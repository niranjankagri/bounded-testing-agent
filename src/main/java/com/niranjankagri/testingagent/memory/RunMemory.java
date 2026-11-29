package com.niranjankagri.testingagent.memory;

import com.niranjankagri.testingagent.reasoning.Decision;
import com.niranjankagri.testingagent.tools.ToolResult;
import com.niranjankagri.testingagent.tools.ToolSpec;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * What the agent remembers within one run: every step so far with what was decided and observed,
 * the findings accepted or rejected, and the requirements checked and found holding. It lives for one run
 * only; the next run starts empty.
 */
public final class RunMemory {

    /**
     * One step.
     *
     * @param id       {@code step-N}, what findings cite as evidence
     * @param decision what the model decided (null when its answer could not be read)
     * @param result   the tool's result for CALL_TOOL steps, else null
     * @param family   the tool family for executed tool calls, else null
     * @param outcome  one line on what happened, as the model will read it next time
     */
    public record Step(String id, int number, Decision decision, ToolResult result, ToolSpec.Family family,
                       String outcome) {
    }

    /** A finding that passed the evidence check, at the step that reported it. */
    public record AcceptedFinding(String step, Decision.Finding finding) {
    }

    /** A requirement shown to hold, at the step that reported it. */
    public record CheckedRequirement(String step, Decision.Check check) {
    }

    private final List<Step> steps = new ArrayList<>();
    private final List<CheckedRequirement> checked = new ArrayList<>();
    private final List<AcceptedFinding> accepted = new ArrayList<>();
    private final List<String> rejected = new ArrayList<>();

    public void add(Step step) {
        steps.add(step);
    }

    public List<Step> steps() {
        return List.copyOf(steps);
    }

    public Optional<Step> step(String id) {
        return steps.stream().filter(s -> s.id().equals(id)).findFirst();
    }

    /** Number the next step gets. */
    public int nextNumber() {
        return steps.size() + 1;
    }

    public void accept(AcceptedFinding finding) {
        accepted.add(finding);
    }

    public List<AcceptedFinding> accepted() {
        return List.copyOf(accepted);
    }

    public void checked(CheckedRequirement requirement) {
        checked.add(requirement);
    }

    public List<CheckedRequirement> checked() {
        return List.copyOf(checked);
    }

    /** Requirement ids already settled: found broken or shown to hold. */
    public java.util.Set<String> covered() {
        java.util.Set<String> ids = new java.util.LinkedHashSet<>();
        accepted.forEach(a -> ids.add(a.finding().requirement()));
        checked.forEach(c -> ids.add(c.check().requirement()));
        return ids;
    }

    /** Remembers why a proposed finding was turned down, so the model can gather what was missing. */
    public void reject(String reason) {
        rejected.add(reason);
    }

    public List<String> rejected() {
        return List.copyOf(rejected);
    }
}
