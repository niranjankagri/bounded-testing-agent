package com.niranjankagri.testingagent.tools.api;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/**
 * Ticket Desk's JSON API for one signed-in user. Used by the app's own API tests and by the agent's API
 * tools, which always sign in as the test user: the agent can never pass a user name, so it cannot act
 * as a real customer.
 */
public final class TicketDeskApi {

    /** One HTTP exchange: status, parsed body (or {@code null}) and how long it took. */
    public record Response(int status, JsonNode body, long millis) {
        public boolean ok() {
            return status >= 200 && status < 300;
        }
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final String baseUrl;
    private String token;

    public TicketDeskApi(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    /**
     * Signs in and keeps the token for the next calls.
     *
     * @return the login response (200 with a token, or 401)
     */
    public Response login(String username, String password) {
        Response r = send("POST", "/api/login", Map.of("username", username, "password", password));
        token = r.ok() ? r.body().get("token").asString() : null;
        return r;
    }

    public Response events() {
        return send("GET", "/api/events", null);
    }

    public Response event(long id) {
        return send("GET", "/api/events/" + id, null);
    }

    public Response myBookings() {
        return send("GET", "/api/bookings", null);
    }

    public Response booking(long id) {
        return send("GET", "/api/bookings/" + id, null);
    }

    public Response book(long eventId, int seats) {
        return send("POST", "/api/bookings", Map.of("eventId", eventId, "seats", seats));
    }

    public Response cancel(long bookingId) {
        return send("DELETE", "/api/bookings/" + bookingId, null);
    }

    private Response send(String method, String path, Object body) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(10))
                .header("Accept", "application/json");
        if (token != null) {
            b.header("Authorization", "Bearer " + token);
        }
        if (body == null) {
            b.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            b.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
        }
        long start = System.nanoTime();
        try {
            HttpResponse<String> response = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
            long millis = (System.nanoTime() - start) / 1_000_000;
            String text = response.body();
            JsonNode json = text == null || text.isBlank() ? null : JSON.readTree(text);
            return new Response(response.statusCode(), json, millis);
        } catch (IOException e) {
            throw new IllegalStateException(method + " " + path + " failed: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted", e);
        }
    }
}
