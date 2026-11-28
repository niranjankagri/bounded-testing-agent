package com.niranjankagri.testingagent.tools.bugs;

import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * A local issue tracker: one JSON file per issue in a folder. Stands in for Jira or GitHub Issues so the
 * repository needs no account and no network; the agent can only reach it through the {@code bug_file}
 * tool, which needs a person's approval first.
 */
public final class IssueTracker {

    /** A filed issue. {@code evidence} lists the trace steps (and screenshots) that support it. */
    public record Issue(String id, String title, String severity, String requirement, String description,
                        List<String> evidence) {
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final Path folder;

    public IssueTracker(Path folder) {
        this.folder = folder;
    }

    /** Files an issue and returns it with its new id ({@code TD-1}, {@code TD-2}, ...). */
    public synchronized Issue file(String title, String severity, String requirement, String description,
                                   List<String> evidence) {
        try {
            Files.createDirectories(folder);
            String id = "TD-" + (list().size() + 1);
            Issue issue = new Issue(id, title, severity, requirement, description, List.copyOf(evidence));
            JSON.writerWithDefaultPrettyPrinter().writeValue(folder.resolve(id + ".json").toFile(), issue);
            return issue;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Every filed issue, oldest first. */
    public synchronized List<Issue> list() {
        if (!Files.isDirectory(folder)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(folder)) {
            List<Issue> issues = new ArrayList<>();
            files.filter(f -> f.getFileName().toString().matches("TD-\\d+\\.json"))
                    .sorted((a, b) -> Integer.compare(number(a), number(b)))
                    .forEach(f -> issues.add(JSON.readValue(f.toFile(), Issue.class)));
            return issues;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static int number(Path f) {
        String name = f.getFileName().toString();
        return Integer.parseInt(name.substring(3, name.length() - 5));
    }
}
