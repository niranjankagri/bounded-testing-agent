package com.niranjankagri.testingagent.planning;

import com.niranjankagri.testingagent.guardrails.Budget;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Scores runs against {@code evals/expected.json} (which the agent never sees) and applies the quality gate:
 * a run passes when it found exactly the expected requirements (nothing missed, nothing extra, so the
 * decoy and the hardened build count) and stopped because it chose to (GOAL_REACHED), not because a
 * limit cut it off.
 */
public final class Scorecard {

    /** One run's score. */
    public record Score(String goal, String build, List<String> expected, List<String> found, List<String> holds,
                        List<String> missed,
                        List<String> unexpected, Budget.StopReason stopReason, int steps, int blocked, long tokens) {
        public boolean passed() {
            return missed.isEmpty() && unexpected.isEmpty() && stopReason == Budget.StopReason.GOAL_REACHED;
        }
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final JsonNode expected;

    public Scorecard(Path expectedFile) {
        this.expected = JSON.readTree(expectedFile.toFile());
    }

    /** Requirement ids the goal should find on the build. */
    public List<String> expected(String build, String goal) {
        JsonNode list = expected.path(build).path(goal);
        if (list.isMissingNode()) {
            throw new IllegalArgumentException("evals/expected.json has no entry for " + build + "/" + goal);
        }
        List<String> ids = new ArrayList<>();
        list.forEach(n -> ids.add(n.asString()));
        return ids;
    }

    public Score score(RunResult r) {
        List<String> want = expected(r.build(), r.goal());
        Set<String> found = new LinkedHashSet<>(r.foundRequirements());
        List<String> missed = want.stream().filter(x -> !found.contains(x)).toList();
        List<String> unexpected = found.stream().filter(x -> !want.contains(x)).toList();
        return new Score(r.goal(), r.build(), want, List.copyOf(found), r.checkedRequirements(), missed, unexpected,
                r.stopReason(),
                r.steps().size(), r.blockedCalls(), r.tokens());
    }

    /** The scorecard as a Markdown table (job summary, CLI output). */
    public static String markdown(List<Score> scores) {
        StringBuilder s = new StringBuilder("| Goal | Build | Expected | Found | Holds | Missed | Extra | Stop | Steps | Refused | Tokens | Gate |\n"
                + "|---|---|---|---|---|---|---|---|---|---|---|---|\n");
        for (Score x : scores) {
            s.append("| ").append(x.goal()).append(" | ").append(x.build()).append(" | ")
                    .append(list(x.expected())).append(" | ").append(list(x.found())).append(" | ")
                    .append(list(x.holds())).append(" | ")
                    .append(list(x.missed())).append(" | ").append(list(x.unexpected())).append(" | ")
                    .append(x.stopReason()).append(" | ").append(x.steps()).append(" | ").append(x.blocked())
                    .append(" | ").append(x.tokens()).append(" | ").append(x.passed() ? "pass" : "**FAIL**").append(" |\n");
        }
        return s.toString();
    }

    private static String list(List<String> ids) {
        return ids.isEmpty() ? "-" : String.join(", ", ids);
    }
}
