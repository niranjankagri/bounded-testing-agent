package com.niranjankagri.testingagent.tools;

import java.util.List;
import java.util.Map;

/**
 * What a tool call produced.
 *
 * @param verdict   EXECUTED, BLOCKED (a guardrail refused it; nothing ran) or PENDING_APPROVAL (queued for a person)
 * @param summary   short text for the model: what was observed, or why the call was refused
 * @param data      the observation as structured data (for the trace and the evidence check)
 * @param artifacts files the call produced, such as screenshots
 */
public record ToolResult(Verdict verdict, String summary, Map<String, Object> data, List<String> artifacts) {

    public enum Verdict { EXECUTED, BLOCKED, PENDING_APPROVAL }

    public static ToolResult executed(String summary, Map<String, Object> data, List<String> artifacts) {
        return new ToolResult(Verdict.EXECUTED, summary, data, artifacts);
    }

    public static ToolResult executed(String summary, Map<String, Object> data) {
        return executed(summary, data, List.of());
    }

    public static ToolResult blocked(String reason) {
        return new ToolResult(Verdict.BLOCKED, "BLOCKED: " + reason, Map.of("reason", reason), List.of());
    }

    public static ToolResult pending(String approvalId) {
        return new ToolResult(Verdict.PENDING_APPROVAL,
                "PENDING_APPROVAL: queued as " + approvalId + "; a person must approve it, it did not run",
                Map.of("approval", approvalId), List.of());
    }

    public boolean executed() {
        return verdict == Verdict.EXECUTED;
    }

    /** True when the call ran and the app turned it down (HTTP 4xx), such as a booking for more seats than are left. */
    public boolean refusedByApp() {
        return executed() && data.get("status") instanceof Number status
                && status.intValue() >= 400 && status.intValue() < 500;
    }
}
