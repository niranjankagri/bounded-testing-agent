package com.niranjankagri.testingagent.guardrails;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Checks a tool call's arguments against the tool's JSON schema (the subset {@code ToolSpec.Schema}
 * produces): required properties, no unknown properties, types, integer ranges, string lengths, enums and
 * list sizes. A model can put anything in a tool call; nothing reaches a tool unchecked.
 */
public final class ArgumentValidator {

    private ArgumentValidator() {
    }

    /**
     * @return why the arguments are refused, or {@code null} when they are valid
     */
    @SuppressWarnings("unchecked")
    public static String problem(Map<String, Object> schema, Map<String, Object> args) {
        Map<String, Object> properties = (Map<String, Object>) schema.get("properties");
        List<String> required = (List<String>) schema.get("required");
        Map<String, Object> given = args == null ? Map.of() : args;
        for (String name : given.keySet()) {
            if (!properties.containsKey(name)) {
                return "unknown argument '" + name + "'";
            }
        }
        for (String name : required) {
            if (!given.containsKey(name) || given.get(name) == null) {
                return "missing argument '" + name + "'";
            }
        }
        for (Map.Entry<String, Object> e : given.entrySet()) {
            String why = valueProblem(e.getKey(), (Map<String, Object>) properties.get(e.getKey()), e.getValue());
            if (why != null) {
                return why;
            }
        }
        return null;
    }

    private static String valueProblem(String name, Map<String, Object> rule, Object value) {
        String type = (String) rule.get("type");
        switch (type) {
            case "integer" -> {
                if (!(value instanceof Number n) || n.doubleValue() != Math.rint(n.doubleValue())) {
                    return "'" + name + "' must be a whole number";
                }
                long v = n.longValue();
                long min = ((Number) rule.get("minimum")).longValue();
                long max = ((Number) rule.get("maximum")).longValue();
                if (v < min || v > max) {
                    return "'" + name + "' must be between " + min + " and " + max;
                }
            }
            case "string" -> {
                if (!(value instanceof String s)) {
                    return "'" + name + "' must be text";
                }
                if (rule.containsKey("enum") && !((Collection<?>) rule.get("enum")).contains(s)) {
                    return "'" + name + "' must be one of " + rule.get("enum");
                }
                if (rule.containsKey("maxLength") && s.length() > ((Number) rule.get("maxLength")).intValue()) {
                    return "'" + name + "' is longer than " + rule.get("maxLength") + " characters";
                }
            }
            case "array" -> {
                if (!(value instanceof List<?> list)) {
                    return "'" + name + "' must be a list";
                }
                if (list.size() > ((Number) rule.get("maxItems")).intValue()) {
                    return "'" + name + "' has more than " + rule.get("maxItems") + " items";
                }
                for (Object item : list) {
                    if (!(item instanceof String)) {
                        return "'" + name + "' must contain text only";
                    }
                }
            }
            default -> {
                return "'" + name + "' has an unsupported type";
            }
        }
        return null;
    }
}
