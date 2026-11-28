package com.niranjankagri.testingagent.tools;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One tool as the agent sees it (name, description, JSON schema of its arguments) plus what the
 * guardrails need to know about it: which family it belongs to, whether it changes data, and whether a
 * person has to approve each call.
 *
 * @param family    what the tool looks at; evidence for a finding must come from two different families
 * @param writes    changes data in the app (counted against the run's write limit)
 * @param sensitive needs a person's approval before it runs
 */
public record ToolSpec(String name, String description, Map<String, Object> inputSchema, Family family,
                       boolean writes, boolean sensitive) {

    /** Kinds of tool: browser, HTTP API, database, existing tests, issue tracker. */
    public enum Family { UI, API, DATABASE, TEST_RUNNER, ISSUE_TRACKER }

    /** Starts a JSON object schema with no extra properties allowed. */
    public static Schema schema() {
        return new Schema();
    }

    /** Small builder for the argument schemas; every schema forbids properties it does not list. */
    public static final class Schema {
        private final Map<String, Object> properties = new LinkedHashMap<>();
        private final java.util.ArrayList<String> required = new java.util.ArrayList<>();

        /** A required integer between {@code min} and {@code max}. */
        public Schema integer(String name, String description, long min, long max) {
            properties.put(name, Map.of("type", "integer", "description", description,
                    "minimum", min, "maximum", max));
            required.add(name);
            return this;
        }

        /** A required string of at most {@code maxLength} characters. */
        public Schema string(String name, String description, int maxLength) {
            properties.put(name, Map.of("type", "string", "description", description, "maxLength", maxLength));
            required.add(name);
            return this;
        }

        /** A required string that must be one of {@code values}. */
        public Schema oneOf(String name, String description, List<String> values) {
            properties.put(name, Map.of("type", "string", "description", description, "enum", values));
            required.add(name);
            return this;
        }

        /** A required list of strings, at most {@code maxItems}. */
        public Schema strings(String name, String description, int maxItems) {
            properties.put(name, Map.of("type", "array", "description", description,
                    "items", Map.of("type", "string", "maxLength", 200), "maxItems", maxItems));
            required.add(name);
            return this;
        }

        public Map<String, Object> build() {
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("type", "object");
            // Ordered maps only: Map.of / Map.copyOf iterate in a different order in every JVM
            s.put("properties", java.util.Collections.unmodifiableMap(new LinkedHashMap<>(properties)));
            s.put("required", List.copyOf(required));
            s.put("additionalProperties", false);
            return s;
        }
    }
}
