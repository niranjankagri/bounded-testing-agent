package com.niranjankagri.testingagent.tools;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Names the values a tool call read, so the same value read by two tools, or before and after a change, can be
 * lined up. The browser says "€45.00", the API {@code priceCents} and the database {@code price_cents}; here all
 * three are "price in cents" of one event. Plain maps, because they travel over MCP as JSON.
 *
 * <p>Only facts: nothing here compares values or knows what a requirement expects.
 */
public final class Readings {

    /** Key in {@link ToolResult#data()}: the values read, each {@code {event, field, value}}. */
    public static final String READ = "readings";
    /** Key in {@link ToolResult#data()}: what a data-changing call did to an event, {@code {event, text}}. */
    public static final String CHANGE = "change";

    public static final String PRICE = "price in cents";
    public static final String SEATS = "seats left";

    private static final Pattern ONE_EVENT_BY_ID = Pattern.compile("\\bfrom\\s+events\\s+where\\s+id\\s*=\\s*([0-9]{1,9})\\s*;?\\s*$");
    private static final Pattern ONLY_EVENTS = Pattern.compile("\\bfrom\\s+events\\b(?!\\s*,)");
    private static final Pattern MORE_THAN_A_PLAIN_READ = Pattern.compile("\\b(join|as|union|group)\\b|\\bselect\\b.*\\bselect\\b|[(]");

    private Readings() {
    }

    static Map<String, Object> of(Object event, String field, Object value) {
        Map<String, Object> reading = new LinkedHashMap<>();
        reading.put("event", String.valueOf(event));
        reading.put("field", field);
        reading.put("value", String.valueOf(value));
        return reading;
    }

    /** Price and seats of the event, or of every event, in an API answer; empty for anything else. */
    static List<Map<String, Object>> ofApi(Object body) {
        List<Map<String, Object>> readings = new ArrayList<>();
        for (Object item : body instanceof List<?> list ? list : java.util.Collections.singletonList(body)) {
            if (item instanceof Map<?, ?> e && e.containsKey("id") && e.containsKey("priceCents")) {
                readings.add(of(e.get("id"), PRICE, e.get("priceCents")));
                readings.add(of(e.get("id"), SEATS, e.get("seatsLeft")));
            }
        }
        return readings;
    }

    /**
     * Price and seats in the rows of a query. Only when it is certain which event a row is: a plain query on
     * {@code events} alone that selects the id or asks for one id. An alias, a join or a calculation could give a
     * column another meaning, so those give no readings; the model still sees the rows themselves.
     */
    static List<Map<String, Object>> ofQuery(String sql, List<Map<String, Object>> rows) {
        String s = sql.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        if (!ONLY_EVENTS.matcher(s).find() || MORE_THAN_A_PLAIN_READ.matcher(s).find()) {
            return List.of();
        }
        Matcher byId = ONE_EVENT_BY_ID.matcher(s);
        String asked = byId.find() ? byId.group(1) : null;
        List<Map<String, Object>> readings = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Object event = row.containsKey("id") ? row.get("id") : asked;
            if (event != null && row.containsKey("price_cents")) {
                readings.add(of(event, PRICE, row.get("price_cents")));
            }
            if (event != null && row.containsKey("seats_left")) {
                readings.add(of(event, SEATS, row.get("seats_left")));
            }
        }
        return readings;
    }

    static Map<String, Object> change(Object event, String text) {
        Map<String, Object> change = new LinkedHashMap<>();
        change.put("event", String.valueOf(event));
        change.put("text", text);
        return change;
    }
}
