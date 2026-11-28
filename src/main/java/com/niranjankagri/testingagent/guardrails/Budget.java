package com.niranjankagri.testingagent.guardrails;

import com.niranjankagri.testingagent.context.Goal;
import com.niranjankagri.testingagent.memory.RunMemory;
import com.niranjankagri.testingagent.reasoning.Decision;
import com.niranjankagri.testingagent.tools.ToolResult;

import java.util.List;
import java.util.Optional;

/**
 * The "Goal / stop limit reached?" diamond: the agent loop asks this before every step. A run stops when
 * any limit is hit, and the report says which one. The loop guards catch a model that is stuck: the same
 * call again and again, or call after call refused by the guardrails.
 */
public final class Budget {

    /** Why a run stopped. Only GOAL_REACHED means the model chose to stop. */
    public enum StopReason {
        GOAL_REACHED, NEEDS_HUMAN, STEP_LIMIT, TOKEN_LIMIT, TIME_LIMIT, REPEATED_CALL, REPEATED_BLOCKS,
        UNREADABLE_MODEL_OUTPUT
    }

    /** Same tool with the same arguments this many times in a row: the model is going round in circles. */
    public static final int MAX_SAME_CALL = 3;
    /** This many refused calls in a row: the model keeps pushing at a guardrail. */
    public static final int MAX_BLOCKED_IN_A_ROW = 3;
    /** This many unreadable answers in a row. */
    public static final int MAX_UNREADABLE_IN_A_ROW = 2;

    private final Goal.Limits limits;

    public Budget(Goal.Limits limits) {
        this.limits = limits;
    }

    public Goal.Limits limits() {
        return limits;
    }

    /**
     * Checks every limit.
     *
     * @param tokens  model tokens used so far
     * @param seconds wall-clock seconds so far
     * @return the reason to stop, or empty to go on
     */
    public Optional<StopReason> check(RunMemory memory, long tokens, long seconds) {
        List<RunMemory.Step> steps = memory.steps();
        if (steps.size() >= limits.maxSteps()) {
            return Optional.of(StopReason.STEP_LIMIT);
        }
        if (tokens >= limits.maxTokens()) {
            return Optional.of(StopReason.TOKEN_LIMIT);
        }
        if (seconds >= limits.maxSeconds()) {
            return Optional.of(StopReason.TIME_LIMIT);
        }
        if (lastAll(steps, MAX_UNREADABLE_IN_A_ROW, s -> s.decision() == null)) {
            return Optional.of(StopReason.UNREADABLE_MODEL_OUTPUT);
        }
        if (lastAll(steps, MAX_BLOCKED_IN_A_ROW, s -> s.result() != null
                && s.result().verdict() == ToolResult.Verdict.BLOCKED)) {
            return Optional.of(StopReason.REPEATED_BLOCKS);
        }
        if (steps.size() >= MAX_SAME_CALL) {
            List<RunMemory.Step> last = steps.subList(steps.size() - MAX_SAME_CALL, steps.size());
            Decision first = last.get(0).decision();
            boolean same = first != null && first.action() == Decision.Action.CALL_TOOL && last.stream().allMatch(s ->
                    s.decision() != null && s.decision().action() == Decision.Action.CALL_TOOL
                            && s.decision().tool().equals(first.tool())
                            && s.decision().arguments().equals(first.arguments()));
            if (same) {
                return Optional.of(StopReason.REPEATED_CALL);
            }
        }
        return Optional.empty();
    }

    private static boolean lastAll(List<RunMemory.Step> steps, int n, java.util.function.Predicate<RunMemory.Step> p) {
        return steps.size() >= n && steps.subList(steps.size() - n, steps.size()).stream().allMatch(p);
    }
}
