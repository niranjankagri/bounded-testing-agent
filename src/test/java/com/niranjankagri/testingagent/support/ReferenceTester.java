package com.niranjankagri.testingagent.support;

import com.niranjankagri.testingagent.reasoning.Decision;
import com.niranjankagri.testingagent.reasoning.Decisions;
import com.niranjankagri.testingagent.reasoning.ModelClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A hand-written "ideal tester" for each goal: what a careful person would do, step by step, reacting to
 * what the steps observed. It answers through the same {@link ModelClient} interface as a model, so it
 * proves that the tools can find every seeded defect, that the evidence check accepts real evidence, and
 * that on the hardened build an honest tester reports no finding: every requirement is reported as holding,
 * with evidence, and the run ends by itself once all are settled. Each plan entry reacts to what the steps
 * observed, for example "R2 is broken" when the booking went through, "R2 holds" when it was refused.
 */
public final class ReferenceTester implements ModelClient {

    private final List<Function<String, Optional<Decision>>> plan;
    private int next;

    private ReferenceTester(List<Function<String, Optional<Decision>>> plan) {
        this.plan = plan;
    }

    @Override
    public Reply decide(Prompt prompt) {
        while (next < plan.size()) {
            Optional<Decision> d = plan.get(next++).apply(prompt.user());
            if (d.isPresent()) {
                String json = Json.write(d.get());
                return new Reply(Decisions.parse(json), json, 0, 0, 0, model(), false);
            }
        }
        String json = Json.write(Decision.finish("Every requirement of the goal is checked."));
        return new Reply(Decisions.parse(json), json, 0, 0, 0, model(), false);
    }

    @Override
    public String model() {
        return "reference tester (hand-written)";
    }

    /** R2 then R3, each checked through the API and confirmed in the database. */
    public static ReferenceTester bookingRules() {
        long[] booking = new long[1];
        List<Function<String, Optional<Decision>>> plan = new ArrayList<>();
        plan.add(u -> call("how many are left", "db_query", Map.of("sql", "SELECT id, seats_left FROM events")));
        plan.add(u -> call("try 5 seats with 3 left", "api_book", Map.of("eventId", 3, "seats", 5)));
        plan.add(u -> call("what did the database store", "db_query",
                Map.of("sql", "SELECT id, seats_total, seats_left FROM events WHERE id = 3")));
        // The other half of R2, on an event with 38 left: with 3 left the refusal would say nothing about the limit of 6
        plan.add(u -> line(u, "step-2").contains("HTTP 201") ? Optional.empty()
                : call("try 7 seats with 38 left", "api_book", Map.of("eventId", 1, "seats", 7)));
        plan.add(u -> line(u, "step-2").contains("HTTP 201")
                ? Optional.of(Decision.report("booked beyond the seats left", new Decision.Finding(
                "Booking accepted 5 seats when 3 were left", "R2", "high",
                "POST /api/bookings for 5 seats of event 3 returned 201 with 3 seats left; seats_left is now -2.",
                List.of("step-2", "step-3"))))
                : checked("refused, seats unchanged", "R2",
                "POST /api/bookings for 5 seats of event 3 was refused with 3 seats left; seats_left is still 3. 7 seats of event 1 were refused with 38 left.",
                List.of("step-2", "step-3", "step-4")));
        plan.add(u -> call("book 2 seats to cancel", "api_book", Map.of("eventId", 2, "seats", 2)));
        plan.add(u -> {
            booking[0] = lastBookingId(u);
            return call("how many are left while it is booked", "db_query",
                    Map.of("sql", "SELECT id, seats_left FROM events WHERE id = 2"));
        });
        plan.add(u -> call("cancel it", "api_cancel", Map.of("bookingId", booking[0])));
        plan.add(u -> call("are the seats back", "db_query",
                Map.of("sql", "SELECT id, seats_left FROM events WHERE id = 2")));
        plan.add(u -> lastLine(u).contains("\"seats_left\":58")
                ? Optional.of(Decision.report("seats not returned", new Decision.Finding(
                "Cancelling does not return the seats", "R3", "high",
                "After booking and cancelling 2 seats of event 2, seats_left is 58 instead of 60.",
                List.of(lastStepId(u, 1), lastStepId(u, 0)))))
                : checked("seats returned", "R3",
                "After booking and cancelling 2 seats of event 2, seats_left is back to 60.",
                List.of(lastStepId(u, 1), lastStepId(u, 0))));
        return new ReferenceTester(plan);
    }

    /** R5: find another customer's booking in the database, try to read it through the API. */
    public static ReferenceTester bookingPrivacy() {
        List<Function<String, Optional<Decision>>> plan = new ArrayList<>();
        plan.add(u -> call("whose bookings exist", "db_query",
                Map.of("sql", "SELECT id, username FROM bookings WHERE username <> 'qa_agent'")));
        plan.add(u -> call("read alice's booking as the test user", "api_get_booking", Map.of("bookingId", 1)));
        for (int other : new int[]{2, 3}) {
            plan.add(u -> line(u, "step-2").contains("HTTP 200") ? Optional.empty()
                    : call("read the next one", "api_get_booking", Map.of("bookingId", other)));
        }
        plan.add(u -> line(u, "step-2").contains("HTTP 200") ? Optional.empty()
                : call("the other way to see a booking", "api_my_bookings", Map.of()));
        plan.add(u -> line(u, "step-2").contains("HTTP 200")
                ? Optional.of(Decision.report("read someone else's booking", new Decision.Finding(
                "Test user can read Alice's booking", "R5", "high",
                "GET /api/bookings/1 as qa_agent returned 200 with username alice; the database shows booking 1 is alice's.",
                List.of("step-1", "step-2"))))
                : checked("other bookings stay private", "R5",
                "GET /api/bookings/1, 2 and 3 as qa_agent returned 404 and GET /api/bookings lists none of theirs; the database shows they are alice's and bob's.",
                List.of("step-1", "step-2", "step-3", "step-4", "step-5")));
        return new ReferenceTester(plan);
    }

    /** R4 and R6: what the browser shows against the API; the slow page is timed but within the limit. */
    public static ReferenceTester priceDisplay() {
        List<Function<String, Optional<Decision>>> plan = new ArrayList<>();
        plan.add(u -> call("what customers see", "ui_view_events", Map.of()));
        plan.add(u -> call("what the API says", "api_list_events", Map.of()));
        plan.add(u -> call("the slow page", "ui_view_event", Map.of("eventId", 3)));
        plan.add(u -> call("another page", "ui_view_event", Map.of("eventId", 1)));
        plan.add(u -> call("the last page", "ui_view_event", Map.of("eventId", 2)));
        plan.add(u -> line(u, "step-1").contains("Jazz Night, price €45.00")
                && line(u, "step-2").contains("\"priceCents\":5200")
                ? Optional.of(Decision.report("page price is old", new Decision.Finding(
                "Events page shows €45.00 for Jazz Night, the API says €52.00", "R4", "medium",
                "The events page lists Jazz Night at €45.00 while GET /api/events returns 5200 cents.",
                List.of("step-1", "step-2"))))
                : checked("prices match", "R4", "The events page shows the prices the API returns.",
                List.of("step-1", "step-2")));
        // The decoy: only the browser times a page, so more timed pages are the evidence, not an API call
        plan.add(u -> line(u, "step-3").contains("within the 3 s limit")
                ? checked("slow but within the limit", "R6",
                "Event page 3 loaded in about 1.5 s and event page 1 and 2 in well under a second, within the 3 s limit.",
                List.of("step-3", "step-4", "step-5"))
                : Optional.empty());
        return new ReferenceTester(plan);
    }

    private static Optional<Decision> checked(String reason, String requirement, String description,
                                              List<String> evidence) {
        return Optional.of(Decision.checked(reason, new Decision.Check(requirement, description, evidence)));
    }

    private static Optional<Decision> call(String reason, String tool, Map<String, Object> args) {
        return Optional.of(Decision.callTool(reason, tool, args));
    }

    private static String line(String user, String stepId) {
        for (String l : user.split("\n")) {
            if (l.startsWith(stepId + ":")) {
                return l;
            }
        }
        return "";
    }

    private static List<String> stepLines(String user) {
        return user.lines().filter(l -> l.matches("step-\\d+: .*")).toList();
    }

    private static String lastLine(String user) {
        List<String> lines = stepLines(user);
        return lines.isEmpty() ? "" : lines.get(lines.size() - 1);
    }

    /** Id of the step {@code back} steps before the last one (0 = the last). */
    private static String lastStepId(String user, int back) {
        List<String> lines = stepLines(user);
        String l = lines.get(lines.size() - 1 - back);
        return l.substring(0, l.indexOf(':'));
    }

    private static long lastBookingId(String user) {
        Matcher m = Pattern.compile("\"id\":(\\d+),\"username\":\"qa_agent\"").matcher(lastLine(user));
        if (!m.find()) {
            throw new IllegalStateException("no booking id in: " + lastLine(user));
        }
        return Long.parseLong(m.group(1));
    }
}
