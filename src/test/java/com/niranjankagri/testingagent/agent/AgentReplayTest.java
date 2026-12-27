package com.niranjankagri.testingagent.agent;

import com.niranjankagri.testingagent.context.Goal;
import com.niranjankagri.testingagent.planning.AgentRunner;
import com.niranjankagri.testingagent.planning.RunResult;
import com.niranjankagri.testingagent.planning.Scorecard;
import com.niranjankagri.testingagent.reasoning.RecordedClient;
import com.niranjankagri.testingagent.support.AgentFixture;
import org.testng.annotations.AfterClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.testng.Assert.assertEquals;

/**
 * The agent as the model really ran it: every goal on both builds, model decisions replayed from
 * {@code recordings/} (made by a real local model in the model workflow), everything else live: app, MCP tool
 * server, guardrails, evidence check, limits.
 *
 * <p>Each replay must reproduce what the model did ({@code recordings/outcomes.json}): the same findings, the
 * same requirements shown to hold, the same stop reason after the same number of steps. A change to the
 * guardrails, the evidence check or the tools that would have treated the model's decisions differently turns
 * this red. Whether the model was good enough is a separate question: the quality gate
 * ({@code evals/expected.json}) is scored and written to the scorecard, not asserted, because the recorded
 * model passes it on 5 of 6 runs.
 */
public class AgentReplayTest {

    private static final Path OUT = Path.of("target", "agent-runs");
    private static final Path RECORDINGS = Path.of("recordings");
    private static final JsonNode OUTCOMES = JsonMapper.builder().build()
            .readTree(RECORDINGS.resolve("outcomes.json").toFile());

    private final List<Scorecard.Score> scores = new ArrayList<>();

    @DataProvider
    public Object[][] runs() {
        List<Object[]> runs = new ArrayList<>();
        for (AgentRunner.Build build : List.of(AgentRunner.Build.DEFECTS, AgentRunner.Build.HARDENED)) {
            for (String goal : List.of("booking-rules", "booking-privacy", "price-display")) {
                runs.add(new Object[]{build, goal});
            }
        }
        return runs.toArray(Object[][]::new);
    }

    @Test(dataProvider = "runs", description = "Replayed agent run does exactly what the recorded model did")
    public void replayReproducesTheRecordedRun(AgentRunner.Build build, String goalId) {
        Goal goal = AgentFixture.goal(goalId);
        RunResult r = new AgentRunner(AgentFixture.KNOWLEDGE, OUT)
                .run(goal, build, new RecordedClient(RECORDINGS), AgentRunner.Channel.MCP);
        scores.add(new Scorecard(Path.of("evals", "expected.json")).score(r));

        JsonNode recorded = OUTCOMES.path(build.key()).path(goalId);
        String where = build.key() + "/" + goalId + " (see " + r.runDir().resolve("report.md") + ")";
        assertEquals(r.foundRequirements(), ids(recorded.path("found")), "findings of " + where);
        assertEquals(r.checkedRequirements(), ids(recorded.path("holds")), "requirements shown to hold in " + where);
        assertEquals(r.stopReason().name(), recorded.path("stop").asString(), "stop reason of " + where);
        assertEquals(r.steps().size(), recorded.path("steps").asInt(), "steps of " + where);
    }

    private static List<String> ids(JsonNode array) {
        List<String> ids = new ArrayList<>();
        array.forEach(n -> ids.add(n.asString()));
        return ids;
    }

    /** The scorecard (quality gate per run) for the CI job summary. */
    @AfterClass(alwaysRun = true)
    public void writeScorecard() throws IOException {
        Files.createDirectories(OUT);
        long passed = scores.stream().filter(Scorecard.Score::passed).count();
        Files.writeString(OUT.resolve("scorecard.md"),
                "# Agent scorecard (replayed recordings of " + OUTCOMES.path("model").asString() + ", model run "
                        + OUTCOMES.path("run").asString() + ")\n\n" + Scorecard.markdown(scores)
                        + "\nQuality gate: " + passed + " of " + scores.size() + " runs pass. The replay test checks "
                        + "that the agent does what the model did; the gate shows whether that was good enough.\n");
    }
}
