package com.niranjankagri.testingagent.context;

import com.niranjankagri.testingagent.memory.RunMemory;
import com.niranjankagri.testingagent.tools.Readings;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The run's own readings, one line per value: every time it was read, in step order, with the calls that changed
 * the event in between. In the model runs of Dec 2026 the numbers that proved a defect were all in the step list,
 * but steps apart and in different formats, and the model did not connect them.
 *
 * <p>It repeats what the steps returned and judges nothing: no "differs", no "should be". Whether two values
 * may differ is what the requirement says, and applying it is the model's job.
 */
final class ReadingTimeline {

    private static final class Line {
        private final StringBuilder text = new StringBuilder();
        private int readings;
        private String changedSince;

        private void add(String part) {
            text.append(text.isEmpty() ? "" : ", ").append(part);
        }
    }

    private ReadingTimeline() {
    }

    /** The lines worth comparing (read at least twice, or read and then changed); empty when there are none. */
    static String lines(List<RunMemory.Step> steps) {
        Map<String, Line> lines = new LinkedHashMap<>();
        for (RunMemory.Step step : steps) {
            if (step.result() == null || !step.result().executed()) {
                continue;
            }
            String tool = step.decision().tool();
            if (step.result().data().get(Readings.READ) instanceof List<?> readings) {
                for (Object item : readings) {
                    Map<?, ?> r = (Map<?, ?>) item;
                    Line line = lines.computeIfAbsent("event " + r.get("event") + ", " + r.get("field"), k -> new Line());
                    line.add(r.get("value") + " (" + step.id() + " " + tool + ")");
                    line.readings++;
                    line.changedSince = null;
                }
            }
            if (step.result().data().get(Readings.CHANGE) instanceof Map<?, ?> change) {
                // Bookings move seats, not prices, so only the seats line shows them
                Line line = lines.get("event " + change.get("event") + ", " + Readings.SEATS);
                if (line != null) {
                    line.add("[" + step.id() + " " + tool + " " + change.get("text") + "]");
                    line.changedSince = step.id();
                }
            }
        }
        StringBuilder s = new StringBuilder();
        lines.forEach((name, line) -> {
            if (line.readings > 1 || line.changedSince != null) {
                s.append("- ").append(name).append(": ").append(line.text)
                        .append(line.changedSince == null ? "" : ", not read since " + line.changedSince).append('\n');
            }
        });
        return s.toString();
    }
}
