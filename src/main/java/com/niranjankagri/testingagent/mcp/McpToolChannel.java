package com.niranjankagri.testingagent.mcp;

import com.niranjankagri.testingagent.tools.ToolChannel;
import com.niranjankagri.testingagent.tools.ToolResult;
import com.niranjankagri.testingagent.tools.ToolSpec;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.ServerParameters;
import io.modelcontextprotocol.client.transport.StdioClientTransport;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.spec.McpError;
import io.modelcontextprotocol.spec.McpSchema;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The agent's side of MCP: starts {@link ToolServer} as a child process (same classpath, stdio transport),
 * lists its tools and calls them. The agent only knows what the server tells it; it cannot reach the app,
 * the database or the tracker any other way.
 */
public final class McpToolChannel implements ToolChannel {

    private final McpSyncClient client;
    private final List<ToolSpec> tools;

    /**
     * Starts the tool server and connects.
     *
     * @param appUrl       the app under test
     * @param databaseFile its SQLite file
     * @param runDir       evidence folder for this run
     * @param allowedTools tools this goal allows
     * @param maxWrites    write limit for this run
     */
    public McpToolChannel(String appUrl, Path databaseFile, Path runDir, Set<String> allowedTools, int maxWrites) {
        ServerParameters server = ServerParameters.builder(Path.of(System.getProperty("java.home"), "bin", "java").toString())
                .args("-cp", System.getProperty("java.class.path"), ToolServer.class.getName(),
                        "--url", appUrl, "--db", databaseFile.toAbsolutePath().toString(),
                        "--run-dir", runDir.toAbsolutePath().toString(),
                        "--tools", String.join(",", allowedTools), "--max-writes", Integer.toString(maxWrites))
                .build();
        StdioClientTransport transport = new StdioClientTransport(server, McpJsonDefaults.getMapper());
        // The server's stderr (logs) is not protocol; drop it instead of mixing it into the agent's output
        transport.setStdErrorHandler(line -> { });
        client = McpClient.sync(transport)
                .clientInfo(new McpSchema.Implementation("bounded-testing-agent", "1.0.0"))
                .requestTimeout(Duration.ofSeconds(120))
                .build();
        client.initialize();
        tools = new ArrayList<>();
        for (McpSchema.Tool t : client.listTools().tools()) {
            Map<String, Object> meta = t.meta() == null ? Map.of() : t.meta();
            tools.add(new ToolSpec(t.name(), t.description(), schema(t.inputSchema()),
                    ToolSpec.Family.valueOf(String.valueOf(meta.getOrDefault("family", "API"))),
                    Boolean.TRUE.equals(meta.get("writes")), Boolean.TRUE.equals(meta.get("sensitive"))));
        }
    }

    @Override
    public List<ToolSpec> tools() {
        return List.copyOf(tools);
    }

    @Override
    @SuppressWarnings("unchecked")
    public ToolResult call(String tool, Map<String, Object> arguments) {
        McpSchema.CallToolResult result;
        try {
            result = client.callTool(new McpSchema.CallToolRequest(tool, arguments));
        } catch (McpError e) {
            // The server does not know the tool (it only lists the goal's tools): refused by the server
            return ToolResult.blocked("tool server: " + e.getMessage());
        }
        if (result.structuredContent() instanceof Map<?, ?> structured) {
            Map<String, Object> s = (Map<String, Object>) structured;
            return new ToolResult(ToolResult.Verdict.valueOf((String) s.get("verdict")), (String) s.get("summary"),
                    s.get("data") == null ? Map.of() : (Map<String, Object>) s.get("data"),
                    s.get("artifacts") == null ? List.of() : (List<String>) s.get("artifacts"));
        }
        // A protocol-level error (for example a tool name the server does not list) has no structured content
        String text = result.content() == null || result.content().isEmpty() ? "error"
                : ((McpSchema.TextContent) result.content().get(0)).text();
        return ToolResult.blocked(text);
    }

    /** The schema as listed by the server; {@code additionalProperties: false} stays as the server sent it. */
    private static Map<String, Object> schema(Map<String, Object> listed) {
        return listed == null ? Map.of("type", "object", "properties", Map.of(), "required", List.of()) : listed;
    }

    @Override
    public void close() {
        client.closeGracefully();
    }
}
