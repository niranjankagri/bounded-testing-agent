package com.niranjankagri.testingagent.reasoning;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Replays a recorded run instead of asking a model, so CI runs the whole agent (real app, real tools,
 * real guardrails) without a model and gets the same decisions every time.
 *
 * <p>A recording only fits the prompt it was made for. If the system prompt, the goal, the tools, the
 * knowledge or the answer format changed since, the stable hash differs and the replay fails loudly
 * instead of replaying decisions made for a different question.
 */
public final class RecordedClient implements ModelClient {

    private final Path root;
    private String model = "replayed recording";

    public RecordedClient(Path root) {
        this.root = root;
    }

    @Override
    public Reply decide(Prompt prompt) {
        Path file = Recording.file(root, prompt.runKey(), prompt.step());
        if (!Files.exists(file)) {
            throw new StaleRecordingException("No recording " + file + ": the run went further than when it was "
                    + "recorded. Record it again (workflow 'Model agent runs', record=true).");
        }
        Recording r = Recording.read(file);
        if (!r.stableHash().equals(prompt.stableHash())) {
            throw new StaleRecordingException("Recording " + file + " was made for a different prompt (hash "
                    + r.stableHash() + ", now " + prompt.stableHash() + "): the system prompt, goal, tools, "
                    + "knowledge or answer format changed. Record it again.");
        }
        model = r.model() + " (replayed)";
        return new Reply(Decisions.parse(r.raw()), r.raw(), r.inputTokens(), r.outputTokens(), r.latencyMs(),
                model, true);
    }

    @Override
    public String model() {
        return model;
    }

    /** The recordings do not match the current prompt or run. */
    public static final class StaleRecordingException extends RuntimeException {
        public StaleRecordingException(String message) {
            super(message);
        }
    }
}
