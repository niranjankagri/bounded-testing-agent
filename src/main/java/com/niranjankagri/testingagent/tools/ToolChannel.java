package com.niranjankagri.testingagent.tools;

import java.util.List;
import java.util.Map;

/**
 * How the agent reaches its tools. {@code McpToolChannel} talks MCP to the tool server in its own
 * process (what a real run uses); {@link LocalToolChannel} calls the same gateway in-process (fast tests).
 * Both end in {@link ToolGateway}, so the guardrails are the same either way.
 */
public interface ToolChannel extends AutoCloseable {

    /** The tools the agent may use in this run. */
    List<ToolSpec> tools();

    /** Asks for one tool call; the result says whether it ran, was blocked or is waiting for approval. */
    ToolResult call(String tool, Map<String, Object> arguments);

    @Override
    default void close() {
    }
}
