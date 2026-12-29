package com.niranjankagri.testingagent.tools;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Names the values a tool call read, so the same value read by two tools can be compared. The browser says
 * "€45.00", the API {@code priceCents} and the database {@code price_cents}; here all three are "price in cents"
 * of one event. Plain maps, because they travel over MCP as JSON. A call that changed an event's seats says so
 * too ({@link #CHANGED}), so a reading can be placed before or after the change.
 */
public final class Readings {

    /** Key in {@link ToolResult#data()}: the values read, each {@code {event, field, value}}. */
    public static final String KEY = "readings";

    /** Key in {@link ToolResult#data()}: the event whose seats this call booked or gave back; absent when refused. */
    public static final String CHANGED = "changedEvent";

    /** Key in {@link ToolResult#data()}: how many seats that call booked or cancelled, as the app answered. */
    public static final String CHANGED_SEATS = "changedSeats";

    /** Key in {@link ToolResult#data()}: the id of the booking that call made or cancelled. */
    public static final String CHANGED_BOOKING = "changedBooking";

    /** Key in {@link ToolResult#data()}: the ids of other customers' bookings that this call showed; absent for none. */
    public static final String OTHERS = "bookingsOfOthers";

    /**
     * Key in {@link ToolResult#data()}: the ids of every other customer's booking, when a query listed all of them;
     * absent for a query that may have left some out.
     */
    public static final String LISTED = "listedBookingsOfOthers";

    public static final String PRICE = "price in cents";
    public static final String SEATS = "seats left";
    public static final String LOAD_TIME = "load time in ms";

    /** Every field a tool can report; the approved knowledge may only name one of these. */
    public static final Set<String> FIELDS = Set.of(PRICE, SEATS, LOAD_TIME);

    /** The tools that report {@link #CHANGED}; the approved knowledge may only name one of these. */
    public static final Set<String> CHANGING_TOOLS = Set.of("api_book", "api_cancel");

    /** The tools that report {@link #OTHERS}; the approved knowledge may only name one of these. */
    public static final Set<String> BOOKING_TOOLS = Set.of("api_my_bookings", "api_get_booking");

    private static final Pattern PLAIN_READ = Pattern.compile("^select [a-z_*, ]+ from events(?: where id ?= ?([0-9]{1,9}))?"
            + "(?: order by [a-z_, ]+)?(?: limit [0-9]+)? ?;?$");
    private static final Pattern ALIAS = Pattern.compile("\\bas\\b");

    /** Every booking, or every one of the others: no LIMIT and no other condition. */
    private static final Pattern BOOKING_LIST = Pattern.compile("^select [a-z_*, ]+ from bookings"
            + "( where username ?(?:!=|<>) ?'([a-z_]+)')?(?: order by [a-z_, ]+)? ?;?$");

    private Readings() {
    }

    public static Map<String, Object> of(Object event, String field, Object value) {
        Map<String, Object> reading = new LinkedHashMap<>();
        reading.put("event", String.valueOf(event));
        reading.put("field", field);
        reading.put("value", String.valueOf(value));
        return reading;
    }

    /** The ids of the bookings in an API answer that belong to somebody else than this user. */
    static List<String> othersBookings(Object body, String user) {
        List<String> others = new ArrayList<>();
        for (Object item : body instanceof List<?> list ? list : java.util.Collections.singletonList(body)) {
            if (item instanceof Map<?, ?> b && b.get("username") != null && !user.equals(b.get("username"))) {
                others.add(String.valueOf(b.get("id")));
            }
        }
        return others;
    }

    /** The price and seats left of the event, or of every event, in an API answer; empty for anything else. */
    static List<Map<String, Object>> ofApi(Object body) {
        List<Map<String, Object>> readings = new ArrayList<>();
        for (Object item : body instanceof List<?> list ? list : java.util.Collections.singletonList(body)) {
            if (item instanceof Map<?, ?> e && e.containsKey("id")) {
                add(readings, e.get("id"), PRICE, e.get("priceCents"));
                add(readings, e.get("id"), SEATS, e.get("seatsLeft"));
            }
        }
        return readings;
    }

    /**
     * The prices and seats left in the rows of a query, only when it is certain which event a row is: a plain query on
     * {@code events} alone that selects the id or asks for one id. An alias, a join or a calculation could give a
     * column another meaning, and a wrong reading would refuse a correct claim, so those give none.
     */
    static List<Map<String, Object>> ofQuery(String sql, List<Map<String, Object>> rows) {
        String s = sql.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        Matcher plain = PLAIN_READ.matcher(s);
        if (!plain.matches() || ALIAS.matcher(s).find()) {
            return List.of();
        }
        List<Map<String, Object>> readings = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Object event = row.containsKey("id") ? row.get("id") : plain.group(1);
            add(readings, event, PRICE, row.get("price_cents"));
            add(readings, event, SEATS, row.get("seats_left"));
        }
        return readings;
    }

    /**
     * The ids of the bookings that are not this user's, or {@code null} when it is not certain that the rows hold all of
     * them: an incomplete list would let a run stop after the bookings it happened to see.
     */
    static List<String> allOthers(String sql, List<Map<String, Object>> rows, boolean truncated, String user) {
        String s = sql.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        Matcher list = BOOKING_LIST.matcher(s);
        if (truncated || !list.matches() || ALIAS.matcher(s).find() || list.group(1) != null && !user.equals(list.group(2))) {
            return null;
        }
        List<String> others = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            if (row.get("id") == null || list.group(1) == null && row.get("username") == null) {
                return null;
            }
            if (list.group(1) != null || !user.equals(row.get("username"))) {
                others.add(String.valueOf(row.get("id")));
            }
        }
        return others;
    }

    private static void add(List<Map<String, Object>> readings, Object event, String field, Object value) {
        if (event != null && value != null) {
            readings.add(of(event, field, value));
        }
    }
}
