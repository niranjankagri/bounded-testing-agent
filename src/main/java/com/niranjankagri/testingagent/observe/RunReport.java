package com.niranjankagri.testingagent.observe;

import com.niranjankagri.testingagent.memory.RunMemory;
import com.niranjankagri.testingagent.planning.RunResult;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The run report: what a person reads after a run. Supported findings with their evidence, why the run
 * stopped, what it used, and what is waiting for a person. Findings are proposals: filing them as bugs
 * needs an approval.
 */
public final class RunReport {

    private RunReport() {
    }

    /** Writes {@code report.md} next to the trace and returns its text. */
    public static String write(RunResult r, Path file) {
        StringBuilder s = new StringBuilder();
        s.append("# Agent run: ").append(r.goal()).append(" on the ").append(r.build()).append(" build\n\n");
        s.append("| | |\n|---|---|\n");
        s.append("| Model | ").append(r.model()).append(" |\n");
        s.append("| Stopped because | ").append(r.stopReason()).append(" |\n");
        s.append("| Steps | ").append(r.steps().size()).append(" |\n");
        s.append("| Tool calls refused by guardrails | ").append(r.blockedCalls()).append(" |\n");
        s.append("| Data-changing calls | ").append(r.writes()).append(" (test user only) |\n");
        s.append("| Model tokens | ").append(r.tokens()).append(" |\n");
        s.append("| Model time | ").append(String.format(java.util.Locale.ROOT, "%.1f s", r.modelMillis() / 1000.0))
                .append(" |\n");
        s.append("| Cost | €0 (local model) |\n\n");

        s.append("## Findings (").append(r.findings().size()).append(")\n\n");
        if (r.findings().isEmpty()) {
            s.append("None.\n\n");
        }
        for (RunMemory.AcceptedFinding f : r.findings()) {
            s.append("### ").append(f.finding().requirement()).append(": ").append(f.finding().title())
                    .append(" (").append(f.finding().severity()).append(")\n\n");
            s.append(f.finding().description()).append("\n\n");
            s.append("Evidence:\n\n");
            for (String id : f.finding().evidence()) {
                r.steps().stream().filter(st -> st.id().equals(id)).findFirst().ifPresent(st -> {
                    s.append("- **").append(id).append("** ").append(st.outcome().replace("|", "\\|")).append('\n');
                    if (st.result() != null) {
                        // Relative to the run folder, so the link works wherever the folder is copied
                        st.result().artifacts().forEach(a -> s.append("  - screenshot: `")
                                .append(r.runDir().toAbsolutePath().relativize(Path.of(a).toAbsolutePath())
                                        .toString().replace('\\', '/'))
                                .append("`\n"));
                    }
                });
            }
            s.append('\n');
        }
        s.append("## Shown to hold (").append(r.checked().size()).append(")\n\n");
        if (r.checked().isEmpty()) {
            s.append("None.\n\n");
        }
        for (RunMemory.CheckedRequirement c : r.checked()) {
            s.append("- **").append(c.check().requirement()).append("** ")
                    .append(c.check().description().replace("\n", " ")).append(" (")
                    .append(String.join(", ", c.check().evidence())).append(")\n");
        }
        if (!r.checked().isEmpty()) {
            s.append('\n');
        }
        if (!r.rejectedFindings().isEmpty()) {
            s.append("## Claims the evidence check turned down\n\n");
            r.rejectedFindings().forEach(x -> s.append("- ").append(x).append('\n'));
            s.append('\n');
        }
        if (!r.approvals().isEmpty()) {
            s.append("## Waiting for a person\n\n");
            s.append("Queued, not run: ").append(String.join(", ", r.approvals()))
                    .append(" (see `approvals/`; `agent approve <run folder> <id> --by <name>`).\n\n");
        }
        if (r.summary() != null && !r.summary().isBlank()) {
            s.append("## Agent's summary\n\n").append(r.summary()).append("\n\n");
        }
        s.append("## Steps\n\n| Step | What happened |\n|---|---|\n");
        for (RunMemory.Step st : r.steps()) {
            String text = st.outcome().replace("|", "\\|").replace("\n", " ");
            s.append("| ").append(st.id()).append(" | ")
                    .append(text.length() > 260 ? text.substring(0, 260) + " ..." : text).append(" |\n");
        }
        s.append("\nFull detail per step (decision, arguments, verdict, latency, tokens): `trace.jsonl`.\n");
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, s.toString());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return s.toString();
    }
}
