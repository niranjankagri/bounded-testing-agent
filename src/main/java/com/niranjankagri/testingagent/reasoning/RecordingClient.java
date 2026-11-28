package com.niranjankagri.testingagent.reasoning;

import java.nio.file.Path;

/** Asks the real model and saves every answer as a {@link Recording}, for {@link RecordedClient} to replay. */
public final class RecordingClient implements ModelClient {

    private final ModelClient real;
    private final Path root;

    public RecordingClient(ModelClient real, Path root) {
        this.real = real;
        this.root = root;
    }

    @Override
    public Reply decide(Prompt prompt) {
        Reply reply = real.decide(prompt);
        new Recording(prompt.step(), prompt.stableHash(), reply.model(), reply.raw(), reply.inputTokens(),
                reply.outputTokens(), reply.latencyMs())
                .write(Recording.file(root, prompt.runKey(), prompt.step()));
        return reply;
    }

    @Override
    public String model() {
        return real.model();
    }
}
