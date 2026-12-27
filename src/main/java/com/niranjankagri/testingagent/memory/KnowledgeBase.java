package com.niranjankagri.testingagent.memory;

import com.niranjankagri.testingagent.tools.Readings;
import com.niranjankagri.testingagent.tools.ToolSpec;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the team has approved: requirements and the defect history, read from
 * {@code knowledge/}. Read-only for the agent: nothing it does in a run is written back here. A person
 * decides what becomes knowledge.
 */
public final class KnowledgeBase {

    private static final Pattern REQUIREMENT = Pattern.compile("^- \\*\\*(R\\d+)\\*\\* (.+?)(?=^- \\*\\*R|^#|\\z)",
            Pattern.MULTILINE | Pattern.DOTALL);
    /** A line of the section "Proved by one kind of tool": {@code - R6: UI. Why only that kind can observe it.} */
    private static final Pattern ONE_SOURCE = Pattern.compile("^- (R\\d+): ([A-Z_]+)\\. (.+)$", Pattern.MULTILINE);

    /** A line of the section "Same value from every source": {@code - R4: price in cents. Why it must be the same.} */
    private static final Pattern SAME_VALUE = Pattern.compile("^- (R\\d+): ([a-z ]+)\\. (.+)$", Pattern.MULTILINE);

    /** A line of the section "Read before and after a change": {@code - R3: seats left around api_cancel. Why.} */
    private static final Pattern AROUND = Pattern.compile("^- (R\\d+): ([a-z ]+) around ([a-z_]+)\\. (.+)$", Pattern.MULTILINE);

    /** A line of the section "Within a limit": {@code - R6: load time in ms at most 3000. Where it is measured.} */
    private static final Pattern LIMIT = Pattern.compile("^- (R\\d+): ([a-z ]+) at most (\\d{1,9})\\. (.+)$", Pattern.MULTILINE);

    /**
     * A requirement that sets a limit for a measured value.
     *
     * @param field the value, one of {@link Readings#FIELDS}
     * @param max   the highest value that still meets the requirement
     */
    public record Limit(String field, long max) {
    }

    /**
     * A requirement about what a change does to a value: a claim needs the value read right before and after it.
     *
     * @param field the value, one of {@link Readings#FIELDS}
     * @param tool  the call that makes the change, one of {@link Readings#CHANGING_TOOLS}
     */
    public record AroundChange(String field, String tool) {
    }

    /**
     * A requirement that only one kind of tool can observe, such as a load time that only the browser measures.
     *
     * @param family the kind of tool whose steps are enough on their own
     * @param why    why no other kind can confirm it, as approved
     */
    public record OneSource(ToolSpec.Family family, String why) {
    }

    private final Map<String, String> requirements;
    private final Map<String, OneSource> oneSource;
    private final Map<String, String> sameValue;
    private final Map<String, AroundChange> aroundChange;
    private final Map<String, Limit> limits;
    private final String defectHistory;

    private KnowledgeBase(Map<String, String> requirements, Map<String, OneSource> oneSource,
                          Map<String, String> sameValue, Map<String, AroundChange> aroundChange,
                          Map<String, Limit> limits, String defectHistory) {
        // Keeps the file's order (Map.copyOf would not): the prompt, and so the recording hash, must not vary
        this.requirements = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(requirements));
        this.oneSource = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(oneSource));
        this.sameValue = Map.copyOf(sameValue);
        this.aroundChange = Map.copyOf(aroundChange);
        this.limits = Map.copyOf(limits);
        this.defectHistory = defectHistory;
    }

    /** Reads {@code requirements.md} and {@code defect-history.md} from a folder. */
    public static KnowledgeBase load(Path folder) {
        try {
            String reqText = Files.readString(folder.resolve("requirements.md"));
            Map<String, String> reqs = new LinkedHashMap<>();
            Matcher m = REQUIREMENT.matcher(reqText);
            while (m.find()) {
                reqs.put(m.group(1), m.group(2).replaceAll("\\s+", " ").strip());
            }
            Map<String, OneSource> one = new LinkedHashMap<>();
            Matcher o = ONE_SOURCE.matcher(section(reqText, "## Proved by one kind of tool"));
            while (o.find()) {
                if (!reqs.containsKey(o.group(1))) {
                    throw new IllegalStateException("requirements.md: " + o.group(1) + " is not a requirement");
                }
                // An unknown kind of tool fails here, not silently at the first claim
                one.put(o.group(1), new OneSource(ToolSpec.Family.valueOf(o.group(2)), o.group(3).strip()));
            }
            Map<String, String> same = new LinkedHashMap<>();
            Matcher v = SAME_VALUE.matcher(section(reqText, "## Same value from every source"));
            while (v.find()) {
                // A field no tool reports would switch the check off without a word
                if (!reqs.containsKey(v.group(1)) || !Readings.FIELDS.contains(v.group(2))) {
                    throw new IllegalStateException("requirements.md: " + v.group() + " names no requirement or no value "
                            + "the tools report " + Readings.FIELDS);
                }
                same.put(v.group(1), v.group(2));
            }
            Map<String, AroundChange> around = new LinkedHashMap<>();
            Matcher a = AROUND.matcher(section(reqText, "## Read before and after a change"));
            while (a.find()) {
                if (!reqs.containsKey(a.group(1)) || !Readings.FIELDS.contains(a.group(2))
                        || !Readings.CHANGING_TOOLS.contains(a.group(3))) {
                    throw new IllegalStateException("requirements.md: " + a.group() + " names no requirement, no value "
                            + Readings.FIELDS + " or no changing tool " + Readings.CHANGING_TOOLS);
                }
                around.put(a.group(1), new AroundChange(a.group(2), a.group(3)));
            }
            Map<String, Limit> limits = new LinkedHashMap<>();
            Matcher l = LIMIT.matcher(section(reqText, "## Within a limit"));
            while (l.find()) {
                if (!reqs.containsKey(l.group(1)) || !Readings.FIELDS.contains(l.group(2))) {
                    throw new IllegalStateException("requirements.md: " + l.group() + " names no requirement or no value "
                            + "the tools report " + Readings.FIELDS);
                }
                limits.put(l.group(1), new Limit(l.group(2), Long.parseLong(l.group(3))));
            }
            return new KnowledgeBase(reqs, one, same, around, limits,
                    Files.readString(folder.resolve("defect-history.md")).strip());
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the knowledge folder " + folder, e);
        }
    }

    /** The text from a heading up to the next one; empty when the file has no such heading. */
    private static String section(String text, String heading) {
        int start = text.indexOf(heading);
        if (start < 0) {
            return "";
        }
        int end = text.indexOf("\n#", start + heading.length());
        return end < 0 ? text.substring(start) : text.substring(start, end);
    }

    /** Requirement id → text, e.g. R2 → "A booking is refused when ...". */
    public Map<String, String> requirements() {
        return requirements;
    }

    public boolean hasRequirement(String id) {
        return requirements.containsKey(id);
    }

    /** The one kind of tool that may prove this requirement alone, if it is one of those. */
    public Optional<OneSource> oneSource(String id) {
        return Optional.ofNullable(oneSource.get(id));
    }

    /** Requirement id → its one kind of tool, in the file's order. */
    public Map<String, OneSource> oneSourceRequirements() {
        return oneSource;
    }

    /**
     * The value that must be the same wherever it is read for this requirement to hold, if it is one of those.
     * Used by the evidence check only: the model is not told about it before a claim is turned down.
     */
    public Optional<String> sameValue(String id) {
        return Optional.ofNullable(sameValue.get(id));
    }

    /** The value to read before and after a change before this requirement can be judged, if it is one of those. */
    public Optional<AroundChange> aroundChange(String id) {
        return Optional.ofNullable(aroundChange.get(id));
    }

    /** The limit a measured value has to stay within for this requirement to hold, if it sets one. */
    public Optional<Limit> limit(String id) {
        return Optional.ofNullable(limits.get(id));
    }

    public String defectHistory() {
        return defectHistory;
    }
}
