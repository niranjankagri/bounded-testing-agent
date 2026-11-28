package com.niranjankagri.testingagent.context;

import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Path;
import java.util.List;

/**
 * The INPUT box: a test goal with the requirements it covers, the tools it may use and its limits. Goals
 * are files in {@code goals/}, written and reviewed by people; the agent reads them and cannot change them.
 */
public record Goal(String id, String title, String objective, List<String> requirements, List<String> allowedTools,
                   Limits budget) {

    /**
     * The goal's stop limits.
     *
     * @param maxSteps   decisions the model may make
     * @param maxTokens  model tokens (prompt + answer) for the whole run
     * @param maxSeconds wall-clock time for the whole run
     * @param maxWrites  data-changing tool calls (enforced by the tools)
     */
    public record Limits(int maxSteps, long maxTokens, long maxSeconds, int maxWrites) {
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public Goal {
        requirements = List.copyOf(requirements);
        allowedTools = List.copyOf(allowedTools);
    }

    /** Reads {@code goals/<id>.json}. */
    public static Goal load(Path file) {
        return JSON.readValue(file.toFile(), Goal.class);
    }
}
