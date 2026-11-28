package com.niranjankagri.testingagent.app;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Ticket Desk's server-rendered pages. Plain HTML with {@code data-testid} attributes, which is what the
 * page objects (and the agent's UI tool through them) locate elements by.
 */
final class Pages {

    private Pages() {
    }

    static String login(String error) {
        return layout("Sign in", null, """
                <h1>Sign in</h1>
                %s
                <form method="post" action="/login" data-testid="login-form">
                  <label>User name <input name="username" data-testid="username" autocomplete="username"></label>
                  <label>Password <input name="password" type="password" data-testid="password"
                         autocomplete="current-password"></label>
                  <button type="submit" data-testid="sign-in">Sign in</button>
                </form>
                """.formatted(error == null ? "" : "<p class=\"error\" data-testid=\"error\">" + esc(error) + "</p>"));
    }

    /**
     * The events list.
     *
     * @param prices price per event id to show; the hardened app passes current prices, the defect passes
     *               the prices from start-up
     */
    static String events(String displayName, List<TicketStore.Event> events, Map<Long, Long> prices) {
        StringBuilder rows = new StringBuilder();
        for (TicketStore.Event e : events) {
            rows.append("""
                    <tr data-testid="event-%d">
                      <td><a href="/events/%d" data-testid="event-link">%s</a></td>
                      <td>%s</td>
                      <td data-testid="price">%s</td>
                      <td data-testid="seats-left">%d</td>
                    </tr>
                    """.formatted(e.id(), e.id(), esc(e.name()), esc(e.venue()), money(prices.get(e.id())),
                    e.seatsLeft()));
        }
        return layout("Events", displayName, """
                <h1>Events</h1>
                <table data-testid="events">
                  <thead><tr><th>Event</th><th>Venue</th><th>Price</th><th>Seats left</th></tr></thead>
                  <tbody>%s</tbody>
                </table>
                """.formatted(rows));
    }

    static String event(String displayName, TicketStore.Event e, String message) {
        return layout(e.name(), displayName, """
                <h1 data-testid="event-name">%s</h1>
                <p>%s &middot; <span data-testid="price">%s</span> &middot;
                   <span data-testid="seats-left">%d</span> seats left</p>
                %s
                <form method="post" action="/events/%d/book" data-testid="booking-form">
                  <label>Seats <input name="seats" type="number" min="1" max="%d" value="1" data-testid="seats"></label>
                  <button type="submit" data-testid="book">Book</button>
                </form>
                """.formatted(esc(e.name()), esc(e.venue()), money(e.priceCents()), e.seatsLeft(),
                message == null ? "" : "<p class=\"error\" data-testid=\"message\">" + esc(message) + "</p>",
                e.id(), TicketStore.MAX_SEATS_PER_BOOKING));
    }

    static String bookings(String displayName, List<TicketStore.Booking> bookings, Map<Long, String> eventNames) {
        StringBuilder rows = new StringBuilder();
        for (TicketStore.Booking b : bookings) {
            String action = b.status().equals("ACTIVE")
                    ? "<form method=\"post\" action=\"/bookings/%d/cancel\"><button data-testid=\"cancel\">Cancel</button></form>"
                    .formatted(b.id())
                    : "";
            rows.append("""
                    <tr data-testid="booking-%d">
                      <td>%d</td><td data-testid="event">%s</td><td data-testid="seats">%d</td>
                      <td data-testid="status">%s</td><td>%s</td>
                    </tr>
                    """.formatted(b.id(), b.id(), esc(eventNames.getOrDefault(b.eventId(), "?")), b.seats(),
                    b.status(), action));
        }
        return layout("My bookings", displayName, """
                <h1>My bookings</h1>
                <table data-testid="bookings">
                  <thead><tr><th>#</th><th>Event</th><th>Seats</th><th>Status</th><th></th></tr></thead>
                  <tbody>%s</tbody>
                </table>
                """.formatted(rows));
    }

    private static String layout(String title, String displayName, String body) {
        String header = displayName == null ? "" : """
                <header data-testid="header">
                  <a href="/events" data-testid="nav-events">Events</a>
                  <a href="/bookings" data-testid="nav-bookings">My bookings</a>
                  <span data-testid="user">%s</span>
                  <form method="post" action="/logout"><button data-testid="sign-out">Sign out</button></form>
                </header>
                """.formatted(esc(displayName));
        return """
                <!doctype html>
                <html lang="en"><head><meta charset="utf-8"><title>%s | Ticket Desk</title>
                <style>
                  body{font-family:system-ui,sans-serif;max-width:760px;margin:2rem auto;padding:0 1rem;color:#1d2430}
                  header{display:flex;gap:1rem;align-items:center;border-bottom:1px solid #d8dde5;padding-bottom:.6rem}
                  header form{margin-left:auto}
                  table{border-collapse:collapse;width:100%%}td,th{text-align:left;padding:.4rem;border-bottom:1px solid #e5e8ee}
                  label{display:block;margin:.5rem 0}.error{color:#b3261e}
                  button{background:#1f5fbf;color:#fff;border:0;border-radius:4px;padding:.4rem .9rem;cursor:pointer}
                </style></head>
                <body>%s<main>%s</main></body></html>
                """.formatted(esc(title), header, body);
    }

    /** Cents as euros with two decimals, e.g. 4500 → "€45.00". */
    static String money(Long cents) {
        return cents == null ? "?" : String.format(Locale.ROOT, "€%d.%02d", cents / 100, cents % 100);
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
