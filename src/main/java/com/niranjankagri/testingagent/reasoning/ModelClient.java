package com.niranjankagri.testingagent.reasoning;

import java.util.Map;

/**
 * The model behind the agent: one prompt in, one {@link Decision} out, with what it cost.
 * {@link OllamaClient} asks a real local model, {@link RecordedClient} replays a recorded run (CI, no
 * model), {@link RecordingClient} asks the real model and saves each answer; tests use scripted models.
 */
public interface ModelClient {

    /**
     * One request.
     *
     * @param runKey      recording folder of this run, e.g. {@code defects/booking-rules}
     * @param step        1-based step number
     * @param system      system prompt
     * @param user        the context for this step
     * @param stableHash  hash of the parts that must not change between recording and replay (system
     *                    prompt, goal, tools, knowledge, answer formats); a replay with a different hash fails
     * @param format      JSON schema the answer must follow
     */
    record Prompt(String runKey, int step, String system, String user, String stableHash, Map<String, Object> format) {
        public Prompt(String runKey, int step, String system, String user, String stableHash) {
            this(runKey, step, system, user, stableHash, Decision.SCHEMA);
        }
    }

    /**
     * The decision and its cost. Replayed replies carry the recorded numbers.
     *
     * @param raw the model's text as received (kept in the trace when it could not be parsed)
     */
    record Reply(Decision decision, String raw, long inputTokens, long outputTokens, long latencyMs, String model,
                 boolean replayed) {
        public long tokens() {
            return inputTokens + outputTokens;
        }
    }

    Reply decide(Prompt prompt);

    /** Model name, as shown in reports. */
    String model();
}
