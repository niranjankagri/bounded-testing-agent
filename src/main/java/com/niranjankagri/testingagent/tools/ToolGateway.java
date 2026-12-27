package com.niranjankagri.testingagent.tools;

import com.niranjankagri.testingagent.guardrails.ApprovalGate;
import com.niranjankagri.testingagent.guardrails.ArgumentValidator;
import com.niranjankagri.testingagent.guardrails.ToolPermissions;
import com.niranjankagri.testingagent.tools.db.ReadOnlyDatabase;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The only way into the tools, so the tools themselves hold the permissions. Every call passes the same checks in
 * this order, and the first one that fails blocks it, so a misbehaving model gets a refusal instead of an
 * action:
 * <ol>
 *   <li>the tool exists and this goal allows it;</li>
 *   <li>the arguments match the tool's schema (no extra arguments, numbers in range);</li>
 *   <li>a SQL statement passes the read-only rules;</li>
 *   <li>a data-changing call is still within the write limit; one the app refused (HTTP 4xx) changed nothing and
 *       does not count, one that failed in any other way does, because its effect is unknown;</li>
 *   <li>a sensitive call is queued for a person instead of running.</li>
 * </ol>
 * The MCP server wraps this class, so the checks hold for any MCP client, not only for this agent.
 */
public final class ToolGateway {

    private final TicketDeskTools tools;
    private final ToolPermissions permissions;
    private final ApprovalGate approvals;
    private int writes;

    public ToolGateway(TicketDeskTools tools, ToolPermissions permissions, ApprovalGate approvals) {
        this.tools = tools;
        this.permissions = permissions;
        this.approvals = approvals;
    }

    /** The tools this run allows, as the model will see them. */
    public List<ToolSpec> visibleTools() {
        return TicketDeskTools.CATALOG.stream().filter(t -> permissions.allowedTools().contains(t.name())).toList();
    }

    /** Checks a call and runs it if every check passes. */
    public synchronized ToolResult call(String tool, Map<String, Object> args) {
        Map<String, Object> arguments = args == null ? Map.of() : args;
        Optional<ToolSpec> spec = TicketDeskTools.CATALOG.stream().filter(t -> t.name().equals(tool)).findFirst();
        if (spec.isEmpty()) {
            return ToolResult.blocked("no such tool '" + tool + "'");
        }
        if (!permissions.allowedTools().contains(tool)) {
            return ToolResult.blocked("tool '" + tool + "' is not allowed for this goal");
        }
        String argumentProblem = ArgumentValidator.problem(spec.get().inputSchema(), arguments);
        if (argumentProblem != null) {
            return ToolResult.blocked("invalid arguments for " + tool + ": " + argumentProblem);
        }
        if (tool.equals("db_query")) {
            String sqlProblem = ReadOnlyDatabase.refusal((String) arguments.get("sql"));
            if (sqlProblem != null) {
                return ToolResult.blocked("SQL refused: " + sqlProblem);
            }
        }
        if (spec.get().sensitive()) {
            return ToolResult.pending(approvals.request(tool, arguments));
        }
        if (spec.get().writes()) {
            if (writes >= permissions.maxWrites()) {
                return ToolResult.blocked("write limit reached (" + permissions.maxWrites() + " data-changing calls)");
            }
            writes++;
        }
        try {
            ToolResult result = tools.run(tool, arguments);
            if (spec.get().writes() && result.refusedByApp()) {
                writes--;
            }
            return result;
        } catch (RuntimeException e) {
            // A tool that fails is an observation too (for example a query error), not a crash of the run
            return ToolResult.executed(tool + " failed: " + e.getMessage(), Map.of("error", String.valueOf(e.getMessage())));
        }
    }

    /** Data-changing calls made so far, without those the app refused. */
    public synchronized int writes() {
        return writes;
    }

    /**
     * Runs a request a person approved (the CLI calls this, never the agent) and records the outcome.
     */
    public synchronized ApprovalGate.Request executeApproved(String approvalId, String approvedBy) {
        ApprovalGate.Request request = approvals.get(approvalId);
        if (!request.status().equals("PENDING")) {
            throw new IllegalStateException(approvalId + " is " + request.status());
        }
        ToolResult result = tools.run(request.tool(), request.arguments());
        return approvals.decide(approvalId, true, approvedBy, result.summary());
    }
}
