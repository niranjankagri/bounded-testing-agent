package com.niranjankagri.testingagent.memory;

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
    private final String defectHistory;

    private KnowledgeBase(Map<String, String> requirements, Map<String, OneSource> oneSource, String defectHistory) {
        // Keeps the file's order (Map.copyOf would not): the prompt, and so the recording hash, must not vary
        this.requirements = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(requirements));
        this.oneSource = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(oneSource));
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
            int section = reqText.indexOf("## Proved by one kind of tool");
            Matcher o = ONE_SOURCE.matcher(section < 0 ? "" : reqText.substring(section));
            while (o.find()) {
                if (!reqs.containsKey(o.group(1))) {
                    throw new IllegalStateException("requirements.md: " + o.group(1) + " is not a requirement");
                }
                // An unknown kind of tool fails here, not silently at the first claim
                one.put(o.group(1), new OneSource(ToolSpec.Family.valueOf(o.group(2)), o.group(3).strip()));
            }
            return new KnowledgeBase(reqs, one, Files.readString(folder.resolve("defect-history.md")).strip());
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the knowledge folder " + folder, e);
        }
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

    public String defectHistory() {
        return defectHistory;
    }
}
