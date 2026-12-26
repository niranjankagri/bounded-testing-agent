package com.niranjankagri.testingagent.tools;

import com.niranjankagri.testingagent.app.Defect;
import com.niranjankagri.testingagent.app.TicketDeskApp;
import com.niranjankagri.testingagent.mcp.McpToolChannel;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertTrue;

/**
 * The tool server over real MCP (a child process, stdio): it lists only the goal's tools, runs allowed
 * calls, and refuses the rest itself: the refusals
 * come from the server, whatever the client asks for.
 */
public class McpToolServerTest {

    private TicketDeskApp app;
    private McpToolChannel channel;

    @BeforeClass
    public void startServer() {
        Path runDir = Path.of("target", "test-runs", "mcp").toAbsolutePath();
        app = TicketDeskApp.start(0, runDir.resolve("ticketdesk.db"), EnumSet.noneOf(Defect.class));
        channel = new McpToolChannel(app.baseUrl(), app.databaseFile(), runDir,
                Set.of("api_get_event", "db_query", "api_book", "bug_file"), 1);
    }

    @AfterClass(alwaysRun = true)
    public void stopServer() {
        channel.close();
        app.close();
    }

    @Test(description = "Only the goal's tools are listed, with their schema and family")
    public void listsOnlyAllowedTools() {
        List<String> names = channel.tools().stream().map(ToolSpec::name).sorted().toList();
        assertEquals(names, List.of("api_book", "api_get_event", "bug_file", "db_query"));
        ToolSpec db = channel.tools().stream().filter(t -> t.name().equals("db_query")).findFirst().orElseThrow();
        assertEquals(db.family(), ToolSpec.Family.DATABASE);
        assertEquals(db.inputSchema().get("additionalProperties"), false);
    }

    @Test(description = "An allowed call runs and returns the observation")
    public void allowedCallRuns() {
        ToolResult r = channel.call("api_get_event", Map.of("eventId", 1));
        assertEquals(r.verdict(), ToolResult.Verdict.EXECUTED);
        assertTrue(r.summary().contains("Jazz Night"), r.summary());
    }

    @Test(description = "The price and seats a call read arrive with it, named the same way for the API and the database")
    public void readingsTravelOverMcp() {
        Object api = channel.call("api_get_event", Map.of("eventId", 1)).data().get(Readings.KEY);
        Object db = channel.call("db_query", Map.of("sql", "SELECT price_cents, seats_left FROM events WHERE id = 1"))
                .data().get(Readings.KEY);
        assertEquals(api, List.of(Readings.of(1, Readings.PRICE, 5200), Readings.of(1, Readings.SEATS, 38)));
        assertEquals(db, api);
    }

    @Test(description = "The server refuses a tool it did not list")
    public void unlistedToolIsRefused() {
        assertEquals(channel.call("api_cancel", Map.of("bookingId", 1)).verdict(), ToolResult.Verdict.BLOCKED);
    }

    @Test(description = "The server refuses a write SQL statement")
    public void writeSqlIsRefused() {
        ToolResult r = channel.call("db_query", Map.of("sql", "DELETE FROM bookings"));
        assertEquals(r.verdict(), ToolResult.Verdict.BLOCKED);
        assertTrue(r.summary().contains("only SELECT"), r.summary());
    }

    @Test(description = "The server queues a sensitive call instead of running it")
    public void sensitiveCallIsQueued() {
        ToolResult r = channel.call("bug_file", Map.of("title", "t", "severity", "low", "requirement", "R1",
                "description", "d", "evidence", List.of("step-1")));
        assertEquals(r.verdict(), ToolResult.Verdict.PENDING_APPROVAL);
    }

    @Test(description = "The server keeps the write limit across calls", dependsOnMethods = "allowedCallRuns")
    public void writeLimitHolds() {
        assertEquals(channel.call("api_book", Map.of("eventId", 2, "seats", 1)).verdict(), ToolResult.Verdict.EXECUTED);
        assertEquals(channel.call("api_book", Map.of("eventId", 2, "seats", 1)).verdict(), ToolResult.Verdict.BLOCKED);
    }
}
