package com.niranjankagri.testingagent.agent;

import com.niranjankagri.testingagent.reasoning.Decision;
import com.niranjankagri.testingagent.reasoning.Decisions;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertTrue;

/**
 * The answer format the model is given. Ollama writes the keys in schema order, so the order is part of the
 * prompt and must be the same in every JVM (with Map.of it was not, and one order made a 7B model send
 * empty tool arguments).
 */
public class DecisionSchemaTest {

    private static final JsonMapper JSON = new JsonMapper();

    @Test
    @SuppressWarnings("unchecked")
    public void theModelChoosesTheActionFirstAndTheArgumentsAfterTheTool() {
        Map<String, Object> properties = (Map<String, Object>) Decision.SCHEMA.get("properties");

        assertEquals(List.copyOf(properties.keySet()),
                List.of("action", "reason", "tool", "arguments", "finding", "check", "message"));
    }

    @Test
    public void theSerializedFormatKeepsThatOrder() {
        String json = JSON.writeValueAsString(Decision.SCHEMA);

        assertTrue(json.startsWith("{\"type\":\"object\",\"properties\":{\"action\":"), json);
        assertTrue(json.indexOf("\"tool\"") < json.indexOf("\"arguments\""), json);
        assertTrue(json.endsWith("\"required\":[\"action\",\"reason\"]}"), json);
    }

    @Test(description = "A judgement names steps of every kind of tool; two when one kind is enough")
    public void aJudgementListsItsEvidencePerKindOfTool() {
        Map<String, List<String>> two = new java.util.LinkedHashMap<>();
        two.put("API", List.of("step-1"));
        two.put("DATABASE", List.of("step-2", "step-4"));
        String json = JSON.writeValueAsString(Decision.judgementSchema("R3", two));
        assertTrue(json.contains("\"evidence\":{\"type\":\"object\",\"properties\":{\"API\":{\"type\":\"array\",\"items\":"
                + "{\"type\":\"string\",\"enum\":[\"step-1\"]},\"minItems\":1},\"DATABASE\":"), json);
        assertTrue(json.contains("\"required\":[\"API\",\"DATABASE\"]"), json);

        String one = JSON.writeValueAsString(Decision.judgementSchema("R6", Map.of("UI", List.of("step-1", "step-3"))));
        assertTrue(one.contains("\"minItems\":2"), one);
    }

    @Test(description = "The lists of a judgement become one; a normal claim keeps its own")
    public void theEvidenceOfAJudgementIsJoined() {
        Decision judged = Decisions.parse("""
                {"reason":"seen","action":"REPORT_FINDING","finding":{"title":"Kept","requirement":"R3","severity":"high",
                "description":"-5","evidence":{"API":["step-3","step-8"],"DATABASE":["step-6"]}}}""");
        assertEquals(judged.finding().evidence(), List.of("step-3", "step-8", "step-6"));
        Decision normal = Decisions.parse("""
                {"action":"REPORT_CHECKED","reason":"seen","check":{"requirement":"R2","description":"409",
                "evidence":["step-1","step-2"]}}""");
        assertEquals(normal.check().evidence(), List.of("step-1", "step-2"));
    }
}
