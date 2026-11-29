package com.niranjankagri.testingagent.reasoning;

import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * A real local model through Ollama's chat API. The answer format is forced with Ollama's structured
 * output ({@code format} = {@link Decision#SCHEMA}); temperature 0 and a fixed seed keep it as repeatable
 * as a local model gets, which is still not fully repeatable: that is why CI replays recordings.
 */
public final class OllamaClient implements ModelClient {

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final String url;
    private final String model;

    /**
     * @param url   Ollama, e.g. {@code http://localhost:11434}
     * @param model e.g. {@code qwen2.5:14b}
     */
    public OllamaClient(String url, String model) {
        this.url = url;
        this.model = model;
    }

    @Override
    public Reply decide(Prompt prompt) {
        Map<String, Object> body = Map.of(
                "model", model,
                "stream", false,
                "format", Decision.SCHEMA,
                "options", Map.of("temperature", 0, "seed", 42, "num_ctx", 12288),
                "messages", List.of(
                        Map.of("role", "system", "content", prompt.system()),
                        Map.of("role", "user", "content", prompt.user())));
        HttpRequest request = HttpRequest.newBuilder(URI.create(url + "/api/chat"))
                .timeout(Duration.ofMinutes(10))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(Decisions.JSON.writeValueAsString(body)))
                .build();
        long start = System.nanoTime();
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            long millis = (System.nanoTime() - start) / 1_000_000;
            if (response.statusCode() != 200) {
                throw new IllegalStateException("Ollama answered " + response.statusCode() + ": " + response.body());
            }
            JsonNode json = Decisions.JSON.readTree(response.body());
            String text = json.path("message").path("content").asString("");
            return new Reply(Decisions.parse(text), text, json.path("prompt_eval_count").asLong(0),
                    json.path("eval_count").asLong(0), millis, model, false);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot reach Ollama at " + url + ": " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted", e);
        }
    }

    @Override
    public String model() {
        return model;
    }
}
