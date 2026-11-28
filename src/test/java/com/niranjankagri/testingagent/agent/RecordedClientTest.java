package com.niranjankagri.testingagent.agent;

import com.niranjankagri.testingagent.reasoning.Decision;
import com.niranjankagri.testingagent.reasoning.ModelClient;
import com.niranjankagri.testingagent.reasoning.RecordedClient;
import com.niranjankagri.testingagent.reasoning.RecordingClient;
import com.niranjankagri.testingagent.support.ScriptedModel;
import org.testng.annotations.Test;

import java.nio.file.Path;
import java.util.Map;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertThrows;
import static org.testng.Assert.assertTrue;

/** Recording and replay: a replay gives back exactly what was recorded, and refuses a changed prompt. */
public class RecordedClientTest {

    private static final Path ROOT = Path.of("target", "test-recordings");

    private static ModelClient.Prompt prompt(int step, String hash) {
        return new ModelClient.Prompt("unit/goal", step, "system", "user " + step, hash);
    }

    @Test(description = "What is recorded is replayed, step by step")
    public void replaysWhatWasRecorded() {
        ModelClient recorder = new RecordingClient(new ScriptedModel()
                .then(Decision.callTool("look", "api_list_events", Map.of()))
                .then(Decision.finish("done")), ROOT);
        recorder.decide(prompt(1, "abc"));
        recorder.decide(prompt(2, "abc"));

        RecordedClient replay = new RecordedClient(ROOT);
        assertEquals(replay.decide(prompt(1, "abc")).decision().tool(), "api_list_events");
        assertEquals(replay.decide(prompt(2, "abc")).decision().action(), Decision.Action.FINISH);
        assertTrue(replay.decide(prompt(1, "abc")).replayed());
    }

    @Test(description = "A changed prompt (other hash) fails loudly", dependsOnMethods = "replaysWhatWasRecorded")
    public void changedPromptFails() {
        assertThrows(RecordedClient.StaleRecordingException.class, () -> new RecordedClient(ROOT).decide(prompt(1, "xyz")));
    }

    @Test(description = "A run longer than the recording fails loudly", dependsOnMethods = "replaysWhatWasRecorded")
    public void missingStepFails() {
        assertThrows(RecordedClient.StaleRecordingException.class, () -> new RecordedClient(ROOT).decide(prompt(9, "abc")));
    }
}
