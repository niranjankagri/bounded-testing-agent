package com.niranjankagri.testingagent.reasoning;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * One recorded model answer: {@code recordings/<build>/<goal>/step-NN.json}. Recordings are made by the
 * weekly model workflow on GitHub (Ollama runs there), reviewed, and committed like test data.
 */
public record Recording(int step, String stableHash, String model, String raw, long inputTokens, long outputTokens,
                        long latencyMs) {

    /** Where step {@code step} of a run is stored. */
    public static Path file(Path root, String runKey, int step) {
        return root.resolve(runKey).resolve("step-%02d.json".formatted(step));
    }

    static Recording read(Path file) {
        return Decisions.JSON.readValue(file.toFile(), Recording.class);
    }

    void write(Path file) {
        try {
            Files.createDirectories(file.getParent());
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot create " + file.getParent(), e);
        }
        Decisions.JSON.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), this);
    }
}
