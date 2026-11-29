package com.niranjankagri.testingagent.context;

import com.niranjankagri.testingagent.memory.KnowledgeBase;
import com.niranjankagri.testingagent.memory.RunMemory;
import com.niranjankagri.testingagent.reasoning.Decision;
import com.niranjankagri.testingagent.tools.TicketDeskTools;
import com.niranjankagri.testingagent.tools.ToolResult;
import com.niranjankagri.testingagent.tools.ToolSpec;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.nio.file.Path;
import java.util.Map;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;

/**
 * What the model reads about its own past steps. A real 7B model ran the same database query three times in a
 * row (model run of 28 Nov); the context now says so plainly, without changing the stable part recordings
 * are tied to.
 */
public class ContextBuilderTest {

    private static final Map<String, Object> QUERY = Map.of("sql", "SELECT id FROM bookings WHERE username != 'qa_agent'");

    private ContextBuilder context;
    private RunMemory memory;

    @BeforeMethod
    public void freshContext() {
        Goal goal = Goal.load(Path.of("goals", "booking-privacy.json"));
        context = new ContextBuilder(goal, KnowledgeBase.load(Path.of("knowledge")), TicketDeskTools.CATALOG);
        memory = new RunMemory();
    }

    @Test
    public void aRepeatedCallIsNamedWithTheStepThatAlreadyMadeIt() {
        query("step-1", 1);
        query("step-2", 2);

        String message = context.userMessage(memory, 8);

        assertTrue(message.contains("step-2: CALL db_query (same call as step-1, same result)"), message);
        assertTrue(message.contains("Your last call repeated step-1."), message);
    }

    @Test
    public void differentCallsGetNoNote() {
        query("step-1", 1);
        memory.add(step("step-2", 2, Decision.callTool("read one", "api_get_booking", Map.of("id", 1)),
                ToolResult.executed("GET /api/bookings/1 -> 200", Map.of()), ToolSpec.Family.API));

        String message = context.userMessage(memory, 8);

        assertFalse(message.contains("same call as"), message);
        assertFalse(message.contains("Your last call repeated"), message);
    }

    @Test
    public void aCallRepeatedEarlierButNotLastIsMarkedWithoutTheReminder() {
        query("step-1", 1);
        query("step-2", 2);
        memory.add(step("step-3", 3, Decision.callTool("read one", "api_get_booking", Map.of("id", 1)),
                ToolResult.executed("GET /api/bookings/1 -> 200", Map.of()), ToolSpec.Family.API));

        String message = context.userMessage(memory, 7);

        assertTrue(message.contains("(same call as step-1, same result)"), message);
        assertFalse(message.contains("Your last call repeated"), message);
    }

    @Test
    public void aBlockedCallIsNotCountedAsAlreadyMade() {
        memory.add(step("step-1", 1, Decision.callTool("query", "db_query", QUERY),
                ToolResult.blocked("guardrail"), null));
        query("step-2", 2);

        assertFalse(context.userMessage(memory, 8).contains("same call as"));
    }

    @Test
    public void theNoteLeavesTheRecordingHashAlone() {
        String before = context.stableHash();
        query("step-1", 1);
        query("step-2", 2);
        context.userMessage(memory, 8);

        assertEquals(context.stableHash(), before);
    }

    private void query(String id, int number) {
        memory.add(step(id, number, Decision.callTool("query", "db_query", QUERY),
                ToolResult.executed("[{\"id\":1}]", Map.of()), ToolSpec.Family.DATABASE));
    }

    private static RunMemory.Step step(String id, int number, Decision decision, ToolResult result,
                                       ToolSpec.Family family) {
        return new RunMemory.Step(id, number, decision, result, family, "CALL " + decision.tool());
    }
}
