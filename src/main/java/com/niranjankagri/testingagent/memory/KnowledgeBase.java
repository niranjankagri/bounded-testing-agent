package com.niranjankagri.testingagent.memory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Memory &amp; Knowledge, the "approved knowledge" half: requirements and the defect history, read from
 * {@code knowledge/}. Read-only for the agent: nothing it does in a run is written back here. A person
 * decides what becomes knowledge.
 */
public final class KnowledgeBase {

    private static final Pattern REQUIREMENT = Pattern.compile("^- \\*\\*(R\\d+)\\*\\* (.+?)(?=^- \\*\\*R|\\z)",
            Pattern.MULTILINE | Pattern.DOTALL);

    private final Map<String, String> requirements;
    private final String defectHistory;

    private KnowledgeBase(Map<String, String> requirements, String defectHistory) {
        // Keeps the file's order (Map.copyOf would not): the prompt, and so the recording hash, must not vary
        this.requirements = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(requirements));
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
            return new KnowledgeBase(reqs, Files.readString(folder.resolve("defect-history.md")).strip());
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

    public String defectHistory() {
        return defectHistory;
    }
}
