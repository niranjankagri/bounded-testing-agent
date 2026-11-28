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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.testng.Assert.assertTrue;

/**
 * The agent as the model really ran it: every goal on both builds, model decisions replayed from
 * {@code recordings/} (made by a real local model in the weekly workflow), everything else live: app,
 * MCP tool server, guardrails, evidence check. Each run must pass the quality gate: exactly the expected
 * findings (nothing missed, nothing on the hardened build, no decoy) and a run that ended because the
 * agent decided it was done.
 */
public class AgentReplayTest {

    private static final Path OUT = Path.of("target", "agent-runs");
    private final List<Scorecard.Score> scores = new ArrayList<>();

    @DataProvider
    public Object[][] runs() {
        List<Object[]> runs = new ArrayList<>();
        for (AgentRunner.Build build : AgentRunner.Build.values()) {
            for (String goal : List.of("booking-rules", "booking-privacy", "price-display")) {
                runs.add(new Object[]{build, goal});
            }
        }
        return runs.toArray(Object[][]::new);
    }

    @Test(dataProvider = "runs", description = "Replayed agent run passes the quality gate")
    public void replayedRunPassesTheGate(AgentRunner.Build build, String goalId) {
        Goal goal = AgentFixture.goal(goalId);
        RunResult r = new AgentRunner(AgentFixture.KNOWLEDGE, OUT)
                .run(goal, build, new RecordedClient(Path.of("recordings")), AgentRunner.Channel.MCP);
        Scorecard.Score score = new Scorecard(Path.of("evals", "expected.json")).score(r);
        scores.add(score);
        assertTrue(score.passed(), "Gate failed for " + build.key() + "/" + goalId + ": " + score
                + "\nSee " + r.runDir().resolve("report.md"));
    }

    /** The scorecard for the CI job summary. */
    @AfterClass(alwaysRun = true)
    public void writeScorecard() throws IOException {
        Files.createDirectories(OUT);
        Files.writeString(OUT.resolve("scorecard.md"),
                "# Agent scorecard (replayed recordings)\n\n" + Scorecard.markdown(scores));
    }
}
