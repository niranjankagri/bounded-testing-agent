package com.niranjankagri.testingagent.planning;

import com.niranjankagri.testingagent.guardrails.Budget;
import com.niranjankagri.testingagent.memory.RunMemory;

import java.nio.file.Path;
import java.util.List;

/**
 * Everything one run produced: the accepted findings, why it stopped, what it used, and where the trace,
 * the report and the evidence are.
 *
 * @param checked      requirements shown to hold
 * @param blockedCalls tool calls the guardrails refused
 * @param approvals    sensitive calls queued for a person (ids)
 */
public record RunResult(String goal, String build, String model, Budget.StopReason stopReason, String summary,
                        List<RunMemory.AcceptedFinding> findings, List<RunMemory.CheckedRequirement> checked,
                        List<String> rejectedFindings,
                        List<RunMemory.Step> steps, int blockedCalls, List<String> approvals, long tokens,
                        long modelMillis, long seconds, int writes, Path runDir) {

    /** Requirement ids of the accepted findings, in order. */
    public List<String> foundRequirements() {
        return findings.stream().map(f -> f.finding().requirement()).toList();
    }

    /** Requirement ids shown to hold, in order. */
    public List<String> checkedRequirements() {
        return checked.stream().map(c -> c.check().requirement()).toList();
    }
}
