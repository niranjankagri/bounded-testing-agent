package com.niranjankagri.testingagent.tools.runner;

import com.niranjankagri.testingagent.app.Defect;
import com.niranjankagri.testingagent.app.TicketDeskApp;
import org.testng.annotations.Test;

import java.nio.file.Path;
import java.util.EnumSet;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertThrows;

/** The run_tests tool's runner: the smoke group passes on the app, and only allow-listed groups run. */
public class ApiSmokeSuiteTest {

    @Test(description = "api-smoke passes against a running app (4 checks)")
    public void smokeGroupPasses() {
        try (TicketDeskApp app = TicketDeskApp.start(0, Path.of("target", "test-apps", "smoke.db"),
                EnumSet.allOf(Defect.class))) {
            SmokeRunner.Outcome o = SmokeRunner.run("api-smoke", app.baseUrl());
            assertEquals(o.failed(), 0, o.failures().toString());
            assertEquals(o.passed(), 4);
        }
    }

    @Test(description = "A group that is not on the list is refused")
    public void unknownGroupIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> SmokeRunner.run("everything", "http://127.0.0.1:1"));
    }
}
