package com.niranjankagri.testingagent.guardrails;

import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Human approval for sensitive tool calls. A sensitive call never runs when the agent asks for it: it is
 * written to {@code approvals/<id>.json} as PENDING, and the agent is told so. A person reviews the file
 * and runs {@code agent approve <id>} or {@code agent reject <id>}; only an approved request is executed,
 * once, by the CLI, never by the agent.
 */
public final class ApprovalGate {

    /** One request. {@code status}: PENDING, APPROVED (and executed), REJECTED. */
    public record Request(String id, String tool, Map<String, Object> arguments, String status, String requestedAt,
                          String decidedBy, String decidedAt, String outcome) {

        Request decided(String status, String by, String at, String outcome) {
            return new Request(id, tool, arguments, status, requestedAt, by, at, outcome);
        }
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final Path folder;
    private final Clock clock;

    public ApprovalGate(Path folder, Clock clock) {
        this.folder = folder;
        this.clock = clock;
    }

    /** Queues a sensitive call and returns its id ({@code A-1}, {@code A-2}, ...). */
    public synchronized String request(String tool, Map<String, Object> arguments) {
        String id = "A-" + (all().size() + 1);
        write(new Request(id, tool, Map.copyOf(arguments), "PENDING", clock.instant().toString(), null, null, null));
        return id;
    }

    /** Every request, oldest first. */
    public synchronized List<Request> all() {
        if (!Files.isDirectory(folder)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(folder)) {
            List<Request> requests = new ArrayList<>();
            files.filter(f -> f.getFileName().toString().matches("A-\\d+\\.json"))
                    .sorted((a, b) -> Integer.compare(number(a), number(b)))
                    .forEach(f -> requests.add(JSON.readValue(f.toFile(), Request.class)));
            return requests;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Requests nobody has decided on yet. */
    public List<Request> pending() {
        return all().stream().filter(r -> r.status().equals("PENDING")).toList();
    }

    public synchronized Request get(String id) {
        return all().stream().filter(r -> r.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("no approval request " + id));
    }

    /**
     * Records a person's decision.
     *
     * @param approved true to approve, false to reject
     * @param by       who decided (required: an approval without a name is not an approval)
     * @param outcome  what happened when it ran (for approvals), or the reason (for rejections)
     */
    public synchronized Request decide(String id, boolean approved, String by, String outcome) {
        if (by == null || by.isBlank()) {
            throw new IllegalArgumentException("a decision needs the name of the person who made it");
        }
        Request r = get(id);
        if (!r.status().equals("PENDING")) {
            throw new IllegalStateException(id + " was already decided: " + r.status());
        }
        Request decided = r.decided(approved ? "APPROVED" : "REJECTED", by, clock.instant().toString(), outcome);
        write(decided);
        return decided;
    }

    private void write(Request r) {
        try {
            Files.createDirectories(folder);
            JSON.writerWithDefaultPrettyPrinter().writeValue(folder.resolve(r.id() + ".json").toFile(), r);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static int number(Path f) {
        String name = f.getFileName().toString();
        return Integer.parseInt(name.substring(2, name.length() - 5));
    }
}
