package com.niranjankagri.testingagent.reasoning;

import java.util.List;
import java.util.Map;

/**
 * What the model decides at one step, as typed data (the model answers in JSON that must match
 * {@link #SCHEMA}). Exactly one of four moves:
 * <ul>
 *   <li>{@code CALL_TOOL}: one bounded action ({@code tool} + {@code arguments});</li>
 *   <li>{@code REPORT_FINDING}: a finding with the steps that prove it (checked before it is accepted);</li>
 *   <li>{@code FINISH}: the goal is covered, with a summary;</li>
 *   <li>{@code ASK_CLARIFICATION}: the agent cannot go on without a person ({@code message} says why).</li>
 * </ul>
 */
public record Decision(Action action, String reason, String tool, Map<String, Object> arguments, Finding finding,
                       String message) {

    public enum Action { CALL_TOOL, REPORT_FINDING, FINISH, ASK_CLARIFICATION }

    /**
     * A finding as the model proposes it.
     *
     * @param requirement the requirement id it breaks (R1..R6)
     * @param evidence    step ids ({@code step-3}) whose observations show it
     */
    public record Finding(String title, String requirement, String severity, String description, List<String> evidence) {
        public Finding {
            evidence = evidence == null ? List.of() : List.copyOf(evidence);
        }
    }

    public Decision {
        arguments = arguments == null ? Map.of() : arguments;
    }

    public static Decision callTool(String reason, String tool, Map<String, Object> arguments) {
        return new Decision(Action.CALL_TOOL, reason, tool, arguments, null, null);
    }

    public static Decision report(String reason, Finding finding) {
        return new Decision(Action.REPORT_FINDING, reason, null, null, finding, null);
    }

    public static Decision finish(String summary) {
        return new Decision(Action.FINISH, summary, null, null, null, summary);
    }

    public static Decision ask(String question) {
        return new Decision(Action.ASK_CLARIFICATION, question, null, null, null, question);
    }

    /** JSON schema of a decision, given to Ollama as the required output format. */
    public static final Map<String, Object> SCHEMA = Map.of(
            "type", "object",
            "properties", Map.of(
                    "action", Map.of("type", "string",
                            "enum", List.of("CALL_TOOL", "REPORT_FINDING", "FINISH", "ASK_CLARIFICATION")),
                    "reason", Map.of("type", "string"),
                    "tool", Map.of("type", "string"),
                    "arguments", Map.of("type", "object"),
                    "finding", Map.of("type", "object", "properties", Map.of(
                            "title", Map.of("type", "string"),
                            "requirement", Map.of("type", "string"),
                            "severity", Map.of("type", "string", "enum", List.of("low", "medium", "high")),
                            "description", Map.of("type", "string"),
                            "evidence", Map.of("type", "array", "items", Map.of("type", "string"))),
                            "required", List.of("title", "requirement", "severity", "description", "evidence")),
                    "message", Map.of("type", "string")),
            "required", List.of("action", "reason"));
}
