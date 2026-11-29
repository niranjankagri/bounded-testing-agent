package com.niranjankagri.testingagent.observe;

import com.niranjankagri.testingagent.memory.RunMemory;
import com.niranjankagri.testingagent.reasoning.ModelClient;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The run's trace: one JSON line per step in {@code trace.jsonl}: what was decided and why, which tool ran
 * with which arguments, the guardrail verdict, what was observed, and the step's latency and tokens.
 * Secrets never reach the trace: argument values whose names look like secrets are masked, and so is
 * anything in the text that looks like a token.
 */
public final class TraceWriter implements AutoCloseable {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Pattern SECRET_NAME = Pattern.compile("(?i)pass(word)?|token|secret|api[_-]?key|authorization");
    /** Session tokens are 36 hex characters; longer hex runs are masked too. */
    private static final Pattern SECRET_VALUE = Pattern.compile("\\b[0-9a-f]{32,}\\b");

    private final Writer out;

    public TraceWriter(Path file) {
        try {
            Files.createDirectories(file.getParent());
            out = Files.newBufferedWriter(file, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Writes one step. */
    public void step(RunMemory.Step step, ModelClient.Reply reply, long toolMillis, String guardrail) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("step", step.id());
        line.put("action", step.decision() == null ? "UNREADABLE" : step.decision().action().name());
        line.put("reason", step.decision() == null ? redact(reply.raw()) : redact(step.decision().reason()));
        if (step.decision() != null && step.decision().tool() != null) {
            line.put("tool", step.decision().tool());
            line.put("arguments", redact(step.decision().arguments()));
        }
        if (step.decision() != null && step.decision().finding() != null) {
            line.put("finding", step.decision().finding());
        }
        if (step.decision() != null && step.decision().check() != null) {
            line.put("check", step.decision().check());
        }
        if (step.result() != null) {
            line.put("verdict", step.result().verdict().name());
            line.put("observed", redact(step.result().summary()));
            line.put("artifacts", step.result().artifacts());
        }
        line.put("guardrail", guardrail);
        line.put("outcome", redact(step.outcome()));
        line.put("modelMs", reply.latencyMs());
        line.put("toolMs", toolMillis);
        line.put("inputTokens", reply.inputTokens());
        line.put("outputTokens", reply.outputTokens());
        line.put("model", reply.model());
        try {
            out.write(JSON.writeValueAsString(line));
            out.write('\n');
            out.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Masks secret-looking argument values (by name) and token-looking text (by shape). */
    public static Map<String, Object> redact(Map<String, Object> arguments) {
        Map<String, Object> copy = new LinkedHashMap<>();
        arguments.forEach((k, v) -> copy.put(k, SECRET_NAME.matcher(k).find() ? "***"
                : v instanceof String s ? redact(s) : v));
        return copy;
    }

    public static String redact(String text) {
        return text == null ? null : SECRET_VALUE.matcher(text).replaceAll("***");
    }

    @Override
    public void close() {
        try {
            out.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
