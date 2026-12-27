package com.niranjankagri.testingagent.reasoning;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the model decides at one step, as typed data (the model answers in JSON that must match
 * {@link #SCHEMA}). Exactly one of five moves:
 * <ul>
 *   <li>{@code CALL_TOOL}: one tool call ({@code tool} + {@code arguments});</li>
 *   <li>{@code REPORT_FINDING}: a finding with the steps that prove it (checked before it is accepted);</li>
 *   <li>{@code REPORT_CHECKED}: a requirement that holds, with the steps that show it (checked the same way);
 *       without it a model has nowhere to put a pass and reports it as a finding;</li>
 *   <li>{@code FINISH}: the goal is covered, with a summary;</li>
 *   <li>{@code ASK_CLARIFICATION}: the agent cannot go on without a person ({@code message} says why).</li>
 * </ul>
 */
public record Decision(Action action, String reason, String tool, Map<String, Object> arguments, Finding finding,
                       Check check, String message) {

    public enum Action { CALL_TOOL, REPORT_FINDING, REPORT_CHECKED, FINISH, ASK_CLARIFICATION }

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

    /**
     * A requirement the model checked and found holding.
     *
     * @param requirement the requirement id (R1..R6)
     * @param description what the steps showed, with the numbers
     * @param evidence    step ids whose observations show it holds
     */
    public record Check(String requirement, String description, List<String> evidence) {
        public Check {
            evidence = evidence == null ? List.of() : List.copyOf(evidence);
        }
    }

    public Decision {
        arguments = arguments == null ? Map.of() : arguments;
    }

    public static Decision callTool(String reason, String tool, Map<String, Object> arguments) {
        return new Decision(Action.CALL_TOOL, reason, tool, arguments, null, null, null);
    }

    public static Decision report(String reason, Finding finding) {
        return new Decision(Action.REPORT_FINDING, reason, null, null, finding, null, null);
    }

    public static Decision checked(String reason, Check check) {
        return new Decision(Action.REPORT_CHECKED, reason, null, null, null, check, null);
    }

    public static Decision finish(String summary) {
        return new Decision(Action.FINISH, summary, null, null, null, null, summary);
    }

    public static Decision ask(String question) {
        return new Decision(Action.ASK_CLARIFICATION, question, null, null, null, null, question);
    }

    /**
     * JSON schema of a decision, given to Ollama as the required output format. Ollama turns it into a
     * grammar that writes the keys in this order, so the order is part of the prompt: the action comes first
     * (the model decides what to do before naming a tool), the arguments after the tool. Built from ordered
     * maps: with {@code Map.of} the order changed from one JVM to the next, and in one order a 7B model
     * named a tool before choosing its action and sent empty arguments (model run of 29 Nov).
     */
    public static final Map<String, Object> SCHEMA = ordered(
            "type", "object",
            "properties", ordered(
                    "action", ordered("type", "string",
                            "enum", List.of("CALL_TOOL", "REPORT_FINDING", "REPORT_CHECKED", "FINISH", "ASK_CLARIFICATION")),
                    "reason", ordered("type", "string"),
                    "tool", ordered("type", "string"),
                    "arguments", ordered("type", "object"),
                    "finding", ordered("type", "object", "properties", ordered(
                            "title", ordered("type", "string"),
                            "requirement", ordered("type", "string"),
                            "severity", ordered("type", "string", "enum", List.of("low", "medium", "high")),
                            "description", ordered("type", "string"),
                            "evidence", ordered("type", "array", "items", ordered("type", "string"))),
                            "required", List.of("title", "requirement", "severity", "description", "evidence")),
                    "check", ordered("type", "object", "properties", ordered(
                            "requirement", ordered("type", "string"),
                            "description", ordered("type", "string"),
                            "evidence", ordered("type", "array", "items", ordered("type", "string"))),
                            "required", List.of("requirement", "description", "evidence")),
                    "message", ordered("type", "string")),
            "required", List.of("action", "reason"));

    /**
     * The answer format of a judgement step: one requirement, broken, holding or impossible to tell. There is no tool
     * call in it, so a model that keeps observing has to say what its observations mean. The evidence is one list per
     * kind of tool: in one list the model named only its database steps, although its reason used the API steps too.
     *
     * @param citable the steps that can be cited, by kind of tool; {@link Decisions} joins the lists again
     */
    public static Map<String, Object> judgementSchema(String requirement, Map<?, List<String>> citable) {
        Map<String, Object> kinds = new LinkedHashMap<>();
        citable.forEach((kind, steps) -> kinds.put(kind.toString(), ordered("type", "array",
                "items", ordered("type", "string", "enum", List.copyOf(steps)), "minItems", citable.size() == 1 ? 2 : 1)));
        Map<String, Object> evidence = ordered("type", "object", "properties", Collections.unmodifiableMap(kinds),
                "required", List.copyOf(kinds.keySet()));
        Map<String, Object> only = ordered("type", "string", "enum", List.of(requirement));
        return ordered(
                "type", "object",
                "properties", ordered(
                        // The reason first here: the model compares its observations before it picks a side
                        "reason", ordered("type", "string"),
                        "action", ordered("type", "string", "enum", List.of(Action.REPORT_FINDING.name(),
                                Action.REPORT_CHECKED.name(), Action.ASK_CLARIFICATION.name())),
                        "finding", ordered("type", "object", "properties", ordered(
                                "title", ordered("type", "string"),
                                "requirement", only,
                                "severity", ordered("type", "string", "enum", List.of("low", "medium", "high")),
                                "description", ordered("type", "string"),
                                "evidence", evidence),
                                "required", List.of("title", "requirement", "severity", "description", "evidence")),
                        "check", ordered("type", "object", "properties", ordered(
                                "requirement", only,
                                "description", ordered("type", "string"),
                                "evidence", evidence),
                                "required", List.of("requirement", "description", "evidence")),
                        "message", ordered("type", "string")),
                "required", List.of("reason", "action"));
    }

    /** An unmodifiable map that keeps the order of its key/value pairs. */
    private static Map<String, Object> ordered(Object... keysAndValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            map.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return Collections.unmodifiableMap(map);
    }
}
