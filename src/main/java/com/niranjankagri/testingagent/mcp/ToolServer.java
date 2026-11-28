package com.niranjankagri.testingagent.mcp;

import com.niranjankagri.testingagent.guardrails.ApprovalGate;
import com.niranjankagri.testingagent.guardrails.ToolPermissions;
import com.niranjankagri.testingagent.tools.TicketDeskTools;
import com.niranjankagri.testingagent.tools.ToolGateway;
import com.niranjankagri.testingagent.tools.ToolResult;
import com.niranjankagri.testingagent.tools.ToolSpec;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.transport.StdioServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;

import java.nio.file.Path;
import java.time.Clock;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.stream.Collectors;

/**
 * Ticket Desk's tools as an MCP server over stdio. Every call goes through {@link ToolGateway}, so the
 * permissions live with the tools: any MCP client (this agent, an IDE, Claude Desktop) gets the same
 * refusals. stdout carries the protocol only; logs go to stderr.
 *
 * <p>Arguments: {@code --url <app> --db <sqlite file> --run-dir <dir> --tools <a,b,c> --max-writes <n>}.
 */
public final class ToolServer {

    private ToolServer() {
    }

    /** Builds the MCP tool specifications for the tools the gateway allows. */
    static List<McpServerFeatures.SyncToolSpecification> specifications(ToolGateway gateway) {
        return gateway.visibleTools().stream().map(spec -> McpServerFeatures.SyncToolSpecification.builder()
                .tool(McpSchema.Tool.builder()
                        .name(spec.name())
                        .description(spec.description())
                        .inputSchema(spec.inputSchema())
                        // Not part of the protocol's checks: lets a client show which box of the diagram it is
                        .meta(Map.of("family", spec.family().name(), "writes", spec.writes(),
                                "sensitive", spec.sensitive()))
                        .build())
                .callHandler((exchange, request) -> toMcp(gateway.call(spec.name(), request.arguments())))
                .build()).toList();
    }

    /** A gateway result as an MCP result: text for any client, the full result as structured content. */
    static McpSchema.CallToolResult toMcp(ToolResult result) {
        Map<String, Object> structured = new LinkedHashMap<>();
        structured.put("verdict", result.verdict().name());
        structured.put("summary", result.summary());
        structured.put("data", result.data());
        structured.put("artifacts", result.artifacts());
        return McpSchema.CallToolResult.builder()
                .addTextContent(result.summary())
                .structuredContent(structured)
                .isError(result.verdict() != ToolResult.Verdict.EXECUTED)
                .build();
    }

    public static void main(String[] args) throws InterruptedException {
        Map<String, String> options = options(args);
        Path runDir = Path.of(options.getOrDefault("--run-dir", "target/agent-runs/mcp"));
        Set<String> allowed = Arrays.stream(options.getOrDefault("--tools",
                        TicketDeskTools.CATALOG.stream().map(ToolSpec::name).collect(Collectors.joining(","))).split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toSet());
        ToolGateway gateway = new ToolGateway(
                new TicketDeskTools(require(options, "--url"), Path.of(require(options, "--db")), runDir),
                new ToolPermissions(allowed, Integer.parseInt(options.getOrDefault("--max-writes", "4"))),
                new ApprovalGate(runDir.resolve("approvals"), Clock.systemUTC()));

        McpSyncServer server = McpServer.sync(new StdioServerTransportProvider(McpJsonDefaults.getMapper()))
                .serverInfo("ticket-desk-tools", "1.0.0")
                .capabilities(McpSchema.ServerCapabilities.builder().tools(false).build())
                .tools(specifications(gateway))
                .build();
        Runtime.getRuntime().addShutdownHook(new Thread(server::close));
        // The transport reads stdin on its own threads; this process lives until the client ends it
        new CountDownLatch(1).await();
    }

    private static Map<String, String> options(String[] args) {
        Map<String, String> options = new LinkedHashMap<>();
        for (int i = 0; i + 1 < args.length; i += 2) {
            options.put(args[i], args[i + 1]);
        }
        return options;
    }

    private static String require(Map<String, String> options, String name) {
        String value = options.get(name);
        if (value == null) {
            throw new IllegalArgumentException("missing " + name);
        }
        return value;
    }
}
