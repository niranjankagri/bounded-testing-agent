package com.niranjankagri.testingagent.evidence;

import com.niranjankagri.testingagent.memory.KnowledgeBase;
import com.niranjankagri.testingagent.memory.RunMemory;
import com.niranjankagri.testingagent.reasoning.Decision;
import com.niranjankagri.testingagent.tools.ToolSpec;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Decides whether a claim is proved: a finding (a requirement is broken) or a check (it holds). A model can
 * claim anything; a claim is only accepted when the run's own steps back it:
 * <ol>
 *   <li>it names a requirement that exists in the approved knowledge, and one the goal covers;</li>
 *   <li>the requirement is not settled yet: a requirement is either broken or holding, once;</li>
 *   <li>it cites at least two steps of this run that exist and whose tool call really ran;</li>
 *   <li>those steps come from at least two different tool families (for example the API said one thing and
 *       the database shows another), so one misleading observation is not enough. The exception is a
 *       requirement the approved knowledge marks as observable by one kind of tool only, such as a load time
 *       that only the browser measures: there the steps must include that kind, and two of its steps are
 *       enough. Asking for a second source there would only reward citing steps that say nothing about it.</li>
 * </ol>
 * What this cannot check is whether the observations mean what the model says they mean: that is what
 * the person approving the bug report is for, and what the scorecard measures against expected results.
 */
public final class EvidenceCheck {

    /** Minimum number of cited steps. */
    public static final int MIN_STEPS = 2;

    private final KnowledgeBase knowledge;
    private final Set<String> goalRequirements;

    public EvidenceCheck(KnowledgeBase knowledge, List<String> goalRequirements) {
        this.knowledge = knowledge;
        this.goalRequirements = Set.copyOf(goalRequirements);
    }

    /**
     * @return why the finding is not supported, or {@code null} when it is
     */
    public String problem(Decision.Finding finding, RunMemory memory) {
        return problem(finding.requirement(), finding.evidence(), memory);
    }

    /**
     * @return why the check is not supported, or {@code null} when it is
     */
    public String problem(Decision.Check check, RunMemory memory) {
        return problem(check.requirement(), check.evidence(), memory);
    }

    private String problem(String requirement, List<String> evidence, RunMemory memory) {
        if (requirement == null || !knowledge.hasRequirement(requirement)) {
            return "names no known requirement (" + requirement + ")";
        }
        if (!goalRequirements.contains(requirement)) {
            return requirement + " is outside this goal (" + goalRequirements + ")";
        }
        if (memory.accepted().stream().anyMatch(a -> a.finding().requirement().equals(requirement))) {
            return "a finding for " + requirement + " was already accepted";
        }
        if (memory.checked().stream().anyMatch(c -> c.check().requirement().equals(requirement))) {
            return requirement + " was already reported as holding";
        }
        List<String> cited = evidence.stream().distinct().toList();
        if (cited.size() < MIN_STEPS) {
            return "cites " + cited.size() + " step(s); at least " + MIN_STEPS + " are needed";
        }
        Set<ToolSpec.Family> families = EnumSet.noneOf(ToolSpec.Family.class);
        for (String id : cited) {
            RunMemory.Step step = memory.step(id).orElse(null);
            if (step == null) {
                return "cites " + id + ", which does not exist";
            }
            if (step.result() == null || !step.result().executed()) {
                return "cites " + id + ", which is not an executed tool call";
            }
            families.add(step.family());
        }
        var one = knowledge.oneSource(requirement);
        if (one.isPresent()) {
            ToolSpec.Family family = one.get().family();
            return families.contains(family) ? null
                    : requirement + " can only be observed with " + family + " steps (" + one.get().why()
                    + "); cite at least one";
        }
        if (families.size() < 2) {
            return "all evidence comes from one source (" + families + "); " + otherSources(families, memory);
        }
        return null;
    }

    /** Points at executed steps from other kinds of tool the run already has, or says to make one. */
    private static String otherSources(Set<ToolSpec.Family> used, RunMemory memory) {
        List<String> others = memory.steps().stream()
                .filter(s -> s.result() != null && s.result().executed() && s.family() != null
                        && !used.contains(s.family()))
                .map(s -> s.id() + " (" + s.family() + ")")
                .limit(5)
                .toList();
        return others.isEmpty()
                ? "confirm it with a call to another kind of tool"
                : "steps from another kind of tool you already have: " + String.join(", ", others);
    }
}
