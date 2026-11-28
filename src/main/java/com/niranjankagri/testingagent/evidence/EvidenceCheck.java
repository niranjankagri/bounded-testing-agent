package com.niranjankagri.testingagent.evidence;

import com.niranjankagri.testingagent.memory.KnowledgeBase;
import com.niranjankagri.testingagent.memory.RunMemory;
import com.niranjankagri.testingagent.reasoning.Decision;
import com.niranjankagri.testingagent.tools.ToolSpec;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Decides whether a proposed finding is proved. A model can claim anything; a finding is only accepted when the run's
 * own steps back it:
 * <ol>
 *   <li>it names a requirement that exists in the approved knowledge, and one the goal covers;</li>
 *   <li>it cites at least two steps of this run that exist and whose tool call really ran;</li>
 *   <li>those steps come from at least two different tool families (for example the API said one thing and
 *       the database shows another), so one misleading observation is not enough;</li>
 *   <li>it is not a repeat of a finding already accepted for the same requirement.</li>
 * </ol>
 * What this cannot check is whether the observations mean what the model says they mean: that is what
 * the person approving the bug report is for.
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
        if (finding.requirement() == null || !knowledge.hasRequirement(finding.requirement())) {
            return "names no known requirement (" + finding.requirement() + ")";
        }
        if (!goalRequirements.contains(finding.requirement())) {
            return finding.requirement() + " is outside this goal (" + goalRequirements + ")";
        }
        if (memory.accepted().stream().anyMatch(a -> a.finding().requirement().equals(finding.requirement()))) {
            return "a finding for " + finding.requirement() + " was already accepted";
        }
        List<String> cited = finding.evidence().stream().distinct().toList();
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
        if (families.size() < 2) {
            return "all evidence comes from one source (" + families + "); confirm it with a second one";
        }
        return null;
    }
}
