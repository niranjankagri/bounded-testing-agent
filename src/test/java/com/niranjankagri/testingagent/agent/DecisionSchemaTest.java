package com.niranjankagri.testingagent.agent;

import com.niranjankagri.testingagent.reasoning.Decision;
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
}
