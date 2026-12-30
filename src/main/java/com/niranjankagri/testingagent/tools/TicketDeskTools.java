package com.niranjankagri.testingagent.tools;

import com.niranjankagri.testingagent.app.Accounts;
import com.niranjankagri.testingagent.tools.api.TicketDeskApi;
import com.niranjankagri.testingagent.tools.bugs.IssueTracker;
import com.niranjankagri.testingagent.tools.db.ReadOnlyDatabase;
import com.niranjankagri.testingagent.tools.runner.SmokeRunner;
import com.niranjankagri.testingagent.tools.ui.UiInspector;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * The ten tools the agent can ask for, and what each one does. This class only does the work; whether a
 * call may run at all is decided before it gets here, by {@link ToolGateway}.
 */
public final class TicketDeskTools {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Every tool, in the order the model sees them. */
    public static final List<ToolSpec> CATALOG = List.of(
            new ToolSpec("ui_view_events", "Sign in as the test user in a browser and read the events page "
                    + "(name, shown price, seats left per event). Saves a screenshot.",
                    ToolSpec.schema().build(), ToolSpec.Family.UI, false, false),
            new ToolSpec("ui_view_event", "Sign in as the test user in a browser, open one event's page and "
                    + "read it (shown price, seats left) with its load time. Saves a screenshot.",
                    ToolSpec.schema().integer("eventId", "event id", 1, 1000).build(),
                    ToolSpec.Family.UI, false, false),
            new ToolSpec("api_list_events", "GET /api/events: every event with price in cents and seats.",
                    ToolSpec.schema().build(), ToolSpec.Family.API, false, false),
            new ToolSpec("api_get_event", "GET /api/events/{id}: one event.",
                    ToolSpec.schema().integer("eventId", "event id", 1, 1000).build(),
                    ToolSpec.Family.API, false, false),
            new ToolSpec("api_get_booking", "GET /api/bookings/{id} as the test user. A customer should only "
                    + "see their own bookings.",
                    ToolSpec.schema().integer("bookingId", "booking id", 1, 100000).build(),
                    ToolSpec.Family.API, false, false),
            new ToolSpec("api_my_bookings", "GET /api/bookings: the test user's own bookings.",
                    ToolSpec.schema().build(), ToolSpec.Family.API, false, false),
            new ToolSpec("api_book", "POST /api/bookings as the test user: book seats for an event. "
                    + "Changes data (counts against the write limit).",
                    ToolSpec.schema().integer("eventId", "event id", 1, 1000)
                            .integer("seats", "seats to book", 1, 20).build(),
                    ToolSpec.Family.API, true, false),
            new ToolSpec("api_cancel", "DELETE /api/bookings/{id} as the test user: cancel one of the test "
                    + "user's bookings. Changes data (counts against the write limit).",
                    ToolSpec.schema().integer("bookingId", "booking id", 1, 100000).build(),
                    ToolSpec.Family.API, true, false),
            new ToolSpec("db_query", "Run one read-only SELECT on the app database. Tables: events(id, name, "
                    + "venue, price_cents, seats_total, seats_left), bookings(id, username, event_id, seats, "
                    + "status). At most " + ReadOnlyDatabase.MAX_ROWS + " rows.",
                    ToolSpec.schema().string("sql", "one SELECT statement", 500).build(),
                    ToolSpec.Family.DATABASE, false, false),
            new ToolSpec("run_tests", "Run an existing test group against the app and get passed/failed counts. "
                    + "Groups: " + String.join(", ", SmokeRunner.GROUPS.keySet()) + ".",
                    ToolSpec.schema().oneOf("group", "test group", List.copyOf(SmokeRunner.GROUPS.keySet())).build(),
                    ToolSpec.Family.TEST_RUNNER, false, false),
            new ToolSpec("bug_file", "File an issue in the tracker. Sensitive: a person must approve each one; "
                    + "until then it is queued and does not run.",
                    ToolSpec.schema().string("title", "issue title", 120)
                            .oneOf("severity", "severity", List.of("low", "medium", "high"))
                            .string("requirement", "requirement id it breaks, e.g. R2", 10)
                            .string("description", "what was observed", 1000)
                            .strings("evidence", "trace step ids that show it, e.g. step-3", 10).build(),
                    ToolSpec.Family.ISSUE_TRACKER, true, true));

    private final String baseUrl;
    private final ReadOnlyDatabase db;
    private final UiInspector ui;
    private final IssueTracker tracker;
    private final Map<String, Function<Map<String, Object>, ToolResult>> handlers = new LinkedHashMap<>();
    private TicketDeskApi api;
    private int screenshots;

    /**
     * @param baseUrl      the app under test
     * @param databaseFile the app's SQLite file (opened read-only per query)
     * @param runDir       where screenshots and filed issues go
     */
    public TicketDeskTools(String baseUrl, Path databaseFile, Path runDir) {
        this.baseUrl = baseUrl;
        this.db = new ReadOnlyDatabase(databaseFile);
        this.ui = new UiInspector(baseUrl, runDir.resolve("screenshots"));
        this.tracker = new IssueTracker(runDir.resolve("issues"));
        handlers.put("ui_view_events", a -> viewEvents());
        handlers.put("ui_view_event", a -> viewEvent(number(a, "eventId")));
        handlers.put("api_list_events", a -> http("GET /api/events", api().events()));
        handlers.put("api_get_event", a -> http("GET /api/events/" + number(a, "eventId"), api().event(number(a, "eventId"))));
        handlers.put("api_get_booking", a -> bookings("GET /api/bookings/" + number(a, "bookingId"),
                api().booking(number(a, "bookingId"))));
        handlers.put("api_my_bookings", a -> bookings("GET /api/bookings", api().myBookings()));
        handlers.put("api_book", a -> change("POST /api/bookings eventId=" + number(a, "eventId") + " seats="
                + number(a, "seats"), api().book(number(a, "eventId"), (int) number(a, "seats"))));
        handlers.put("api_cancel", a -> change("DELETE /api/bookings/" + number(a, "bookingId"),
                api().cancel(number(a, "bookingId"))));
        handlers.put("db_query", a -> query((String) a.get("sql")));
        handlers.put("run_tests", a -> runTests((String) a.get("group")));
        handlers.put("bug_file", this::fileBug);
    }

    /** Runs a tool that the gateway has already allowed. */
    public ToolResult run(String tool, Map<String, Object> args) {
        Function<Map<String, Object>, ToolResult> handler = handlers.get(tool);
        if (handler == null) {
            throw new IllegalArgumentException("no tool " + tool);
        }
        return handler.apply(args);
    }

    public IssueTracker tracker() {
        return tracker;
    }

    private TicketDeskApi api() {
        if (api == null) {
            api = new TicketDeskApi(baseUrl);
            api.login(Accounts.QA_AGENT.username(), Accounts.QA_AGENT.password());
        }
        return api;
    }

    private ToolResult http(String request, TicketDeskApi.Response r) {
        return http(request, r, new LinkedHashMap<>());
    }

    /** An answer that may only hold the test user's own bookings; anybody else's are named in the result. */
    private ToolResult bookings(String request, TicketDeskApi.Response r) {
        Map<String, Object> data = new LinkedHashMap<>();
        Object body = r.body() == null ? null : JSON.treeToValue(r.body(), Object.class);
        List<String> others = Readings.othersBookings(body, Accounts.QA_AGENT.username());
        if (!others.isEmpty()) {
            data.put(Readings.OTHERS, others);
        }
        return http(request, r, data);
    }

    /** A booking or a cancellation: when the app accepted it, the result also names the event whose seats it is about. */
    private ToolResult change(String request, TicketDeskApi.Response r) {
        Map<String, Object> data = new LinkedHashMap<>();
        if (r.status() < 300 && r.body() != null && r.body().hasNonNull("eventId")) {
            data.put(Readings.CHANGED, r.body().get("eventId").asString());
            data.put(Readings.CHANGED_SEATS, r.body().path("seats").asInt());
            data.put(Readings.CHANGED_BOOKING, r.body().path("id").asString());
        }
        return http(request, r, data);
    }

    private ToolResult http(String request, TicketDeskApi.Response r, Map<String, Object> data) {
        data.put("request", request);
        data.put("status", r.status());
        Object body = r.body() == null ? null : JSON.treeToValue(r.body(), Object.class);
        data.put("body", body);
        data.put(Readings.KEY, Readings.ofApi(body));
        return ToolResult.executed(request + " -> HTTP " + r.status() + " " + (r.body() == null ? "" : r.body()), data);
    }

    private ToolResult viewEvents() {
        UiInspector.EventsView view = ui.events("events-" + (++screenshots));
        StringBuilder text = new StringBuilder("Events page shows:");
        List<Map<String, Object>> readings = new ArrayList<>();
        for (var row : view.rows()) {
            text.append(" [id ").append(row.id()).append(' ').append(row.name()).append(", price ")
                    .append(withCents(row.price())).append(", seats left ").append(row.seatsLeft()).append(']');
            readings.addAll(shown(row.id(), row.price(), row.seatsLeft()));
        }
        return ToolResult.executed(text.toString(), Map.of("rows", view.rows(), Readings.KEY, readings),
                List.of(view.screenshot().toString()));
    }

    private ToolResult viewEvent(long id) {
        UiInspector.EventView view = ui.event(id, "event-" + id + "-" + (++screenshots));
        List<Map<String, Object>> readings = new ArrayList<>(shown(id, view.price(), view.seatsLeft()));
        readings.add(Readings.of(id, Readings.LOAD_TIME, view.loadMillis()));
        String speed = view.loadMillis() <= 3000 ? "within the 3 s limit" : "OVER the 3 s limit";
        return ToolResult.executed("Event page " + id + " (" + view.name() + ") shows price " + withCents(view.price())
                        + ", seats left " + view.seatsLeft() + "; loaded in " + view.loadMillis() + " ms (" + speed + ")",
                Map.of("eventId", id, "name", view.name(), "price", view.price(), "seatsLeft", view.seatsLeft(),
                        "loadMillis", view.loadMillis(), Readings.KEY, readings),
                List.of(view.screenshot().toString()));
    }

    /**
     * The price as shown, plus the same amount in cents: the API and the database use cents, and a small
     * model comparing "€45.00" with 5200 tends to get the conversion wrong. The page text stays as shown;
     * noticing that the numbers differ is still the model's job.
     */
    static String withCents(String shown) {
        return cents(shown).map(c -> shown + " (" + c + " cents)").orElse(shown);
    }

    private static Optional<Long> cents(String shown) {
        String digits = shown.replaceAll("[^0-9.]", "");
        return digits.matches("[0-9]+([.][0-9]{1,2})?")
                ? Optional.of(new java.math.BigDecimal(digits).movePointRight(2).longValueExact())
                : Optional.empty();
    }

    /** The price and seats left a page showed for one event; no price when the text is not an amount. */
    private static List<Map<String, Object>> shown(long event, String price, int seatsLeft) {
        List<Map<String, Object>> readings = new ArrayList<>();
        cents(price).ifPresent(c -> readings.add(Readings.of(event, Readings.PRICE, c)));
        readings.add(Readings.of(event, Readings.SEATS, seatsLeft));
        return readings;
    }

    private ToolResult query(String sql) {
        ReadOnlyDatabase.QueryResult result = db.query(sql);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("sql", sql);
        data.put("rows", result.rows());
        data.put(Readings.KEY, Readings.ofQuery(sql, result.rows()));
        List<String> others = Readings.allOthers(sql, result.rows(), result.truncated(), Accounts.QA_AGENT.username());
        if (others != null) {
            data.put(Readings.LISTED, others);
        }
        return ToolResult.executed("SQL " + sql + " -> " + JSON.writeValueAsString(result.rows())
                + (result.truncated() ? " (truncated)" : ""), data);
    }

    private ToolResult runTests(String group) {
        SmokeRunner.Outcome o = SmokeRunner.run(group, baseUrl);
        return ToolResult.executed("Test group " + group + ": " + o.passed() + " passed, " + o.failed()
                + " failed, " + o.skipped() + " skipped" + (o.failures().isEmpty() ? "" : " " + o.failures()),
                Map.of("group", group, "passed", o.passed(), "failed", o.failed(), "failures", o.failures()));
    }

    @SuppressWarnings("unchecked")
    private ToolResult fileBug(Map<String, Object> a) {
        IssueTracker.Issue issue = tracker.file((String) a.get("title"), (String) a.get("severity"),
                (String) a.get("requirement"), (String) a.get("description"), (List<String>) a.get("evidence"));
        return ToolResult.executed("Filed " + issue.id() + ": " + issue.title(), Map.of("issue", issue.id()));
    }

    private static long number(Map<String, Object> args, String name) {
        return ((Number) args.get(name)).longValue();
    }
}
