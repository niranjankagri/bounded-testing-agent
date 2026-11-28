package com.niranjankagri.testingagent.agent;

import com.niranjankagri.testingagent.planning.AgentRunner;
import com.niranjankagri.testingagent.planning.RunResult;
import com.niranjankagri.testingagent.planning.Scorecard;
import com.niranjankagri.testingagent.support.AgentFixture;
import com.niranjankagri.testingagent.support.ReferenceTester;
import org.testng.annotations.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertTrue;

/**
 * The whole wiring a real run uses: fresh app, tool server as an MCP child process, loop, report, trace,
 * scorecard. The reference tester stands in for the model.
 */
public class RunnerOverMcpTest {

    private static final Path OUT = Path.of("target", "test-runs", "runner");

    @Test(description = "booking-privacy over MCP: R5 found, report and trace written, scorecard passes")
    public void privacyRunOverMcp() throws Exception {
        RunResult r = new AgentRunner(AgentFixture.KNOWLEDGE, OUT)
                .run(AgentFixture.goal("booking-privacy"), AgentRunner.Build.DEFECTS, ReferenceTester.bookingPrivacy(),
                        AgentRunner.Channel.MCP);
        assertEquals(r.foundRequirements(), List.of("R5"));

        String report = Files.readString(r.runDir().resolve("report.md"));
        assertTrue(report.contains("### R5: Test user can read Alice's booking"), report);
        assertTrue(report.contains("**step-2** CALL api_get_booking"), report);
        assertEquals(Files.readAllLines(r.runDir().resolve("trace.jsonl")).size(), r.steps().size());

        Scorecard.Score score = new Scorecard(Path.of("evals", "expected.json")).score(r);
        assertTrue(score.passed(), score.toString());
    }
}
