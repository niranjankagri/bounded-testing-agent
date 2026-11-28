package com.niranjankagri.testingagent.tools.runner;

import org.testng.ITestContext;
import org.testng.ITestListener;
import org.testng.ITestResult;
import org.testng.TestNG;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Runs an existing TestNG group in-process for the {@code run_tests} tool and reports the outcome. Only
 * groups in {@link #GROUPS} can be run: the agent picks a group by name, never a class or a command.
 */
public final class SmokeRunner {

    /** Allow-listed groups and the classes that hold them. */
    public static final Map<String, Class<?>> GROUPS = Map.of("api-smoke", ApiSmokeChecks.class);

    /** Outcome of a run: counts and one line per failed test. */
    public record Outcome(String group, int passed, int failed, int skipped, List<String> failures) {
    }

    private SmokeRunner() {
    }

    /**
     * Runs one group against an app.
     *
     * @param group   a key of {@link #GROUPS}
     * @param baseUrl the app under test
     */
    public static synchronized Outcome run(String group, String baseUrl) {
        Class<?> holder = GROUPS.get(group);
        if (holder == null) {
            throw new IllegalArgumentException("unknown test group " + group + "; allowed: " + GROUPS.keySet());
        }
        String previous = System.getProperty("ticketdesk.url");
        System.setProperty("ticketdesk.url", baseUrl);
        Collector collector = new Collector();
        try {
            TestNG testng = new TestNG(false);
            testng.setTestClasses(new Class<?>[]{holder});
            testng.setGroups(group);
            testng.setUseDefaultListeners(false);
            testng.setVerbose(0);
            testng.addListener(collector);
            testng.run();
        } finally {
            if (previous == null) {
                System.clearProperty("ticketdesk.url");
            } else {
                System.setProperty("ticketdesk.url", previous);
            }
        }
        return new Outcome(group, collector.passed, collector.failed, collector.skipped, collector.failures);
    }

    private static final class Collector implements ITestListener {
        int passed;
        int failed;
        int skipped;
        final List<String> failures = new ArrayList<>();

        @Override
        public void onTestSuccess(ITestResult result) {
            passed++;
        }

        @Override
        public void onTestFailure(ITestResult result) {
            failed++;
            failures.add(result.getMethod().getMethodName() + ": " + result.getThrowable().getMessage());
        }

        @Override
        public void onTestSkipped(ITestResult result) {
            skipped++;
        }

        @Override
        public void onFinish(ITestContext context) {
            // counts are complete
        }
    }
}
