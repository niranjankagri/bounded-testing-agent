package com.niranjankagri.testingagent.app;

import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;
import io.javalin.json.JavalinJackson3;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Ticket Desk: the small app the agent tests. A JSON API under {@code /api} (Bearer token) and the same
 * features as server-rendered pages (session cookie). Started with a set of {@link Defect}s; with none it
 * is the hardened build.
 *
 * <p>Two things happen at start-up on purpose: the events page caches the prices it sees, then the box
 * office raises the Jazz Night price (45.00 → 52.00). Only with {@link Defect#STALE_PRICE} does the page
 * keep showing the cached price. And the Chamber Concert page waits 1.5 s ("seating plan"): slow, but within
 * the 3 s page-load requirement, so a decoy, not a defect.
 */
public final class TicketDeskApp implements AutoCloseable {

    /** Event whose price changes after start-up. */
    public static final long PRICE_CHANGED_EVENT = 1;
    public static final long OLD_PRICE_CENTS = 4500;
    public static final long NEW_PRICE_CENTS = 5200;
    /** Event whose page is slow on purpose, and how slow. */
    public static final long SLOW_EVENT = 3;
    public static final long SLOW_PAGE_MILLIS = 1500;
    /** The same page with {@link Defect#PAGE_OVER_LIMIT}: over the 3 s requirement. */
    public static final long TOO_SLOW_PAGE_MILLIS = 3500;
    /** The same page with {@link Defect#SLOW_PAGE_JUST_OVER_LIMIT}. */
    static final long JUST_TOO_SLOW_PAGE_MILLIS = 3200;
    /** Every event page with {@link Defect#ALL_PAGES_OVER_LIMIT}. */
    static final long ALL_SLOW_PAGE_MILLIS = 3300;

    private static final String SESSION_COOKIE = "td_session";

    private final TicketStore store;
    private final Set<Defect> defects;
    private final Path databaseFile;
    private final Map<Long, Long> startupPrices;
    private final Map<String, String> sessions = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final Javalin server;

    private TicketDeskApp(Path databaseFile, Set<Defect> defects) {
        this.databaseFile = databaseFile.toAbsolutePath();
        this.defects = Set.copyOf(defects);
        this.store = new TicketStore(databaseFile, defects);
        this.startupPrices = store.events().stream()
                .collect(Collectors.toMap(TicketStore.Event::id, TicketStore.Event::priceCents));
        store.updatePrice(PRICE_CHANGED_EVENT, NEW_PRICE_CENTS);
        this.server = Javalin.create(config -> {
            config.jsonMapper(new JavalinJackson3(JsonMapper.builder().build(), false));
            config.startup.showJavalinBanner = false;
            api(config.routes);
            pages(config.routes);
            config.routes.exception(TicketStore.BookingException.class, (e, ctx) -> {
                ctx.status(e.status());
                if (ctx.path().startsWith("/api/")) {
                    ctx.json(Map.of("error", e.getMessage()));
                } else {
                    ctx.result(e.getMessage());
                }
            });
        });
    }

    /**
     * Starts the app.
     *
     * @param port         0 for a free port
     * @param databaseFile SQLite file (recreated)
     * @param defects      defects to switch on; empty for the hardened build
     */
    public static TicketDeskApp start(int port, Path databaseFile, Set<Defect> defects) {
        TicketDeskApp app = new TicketDeskApp(databaseFile, defects);
        app.server.start("127.0.0.1", port == 0 ? browserSafeFreePort() : port);
        return app;
    }

    /**
     * Browsers refuse some ports (1719, 1720, 5060, 6000 ... up to 10080) with ERR_UNSAFE_PORT, and Windows
     * hands those out as free ports too: a UI test once got 1719. Above 10080 none is blocked.
     */
    static final int HIGHEST_BROWSER_BLOCKED_PORT = 10080;

    /**
     * A free local port that every browser will open. Random ports above the blocked range, because asking
     * the OS for "any free port" on Windows returns ports in sequence, often all below 10080.
     */
    static int browserSafeFreePort() {
        java.util.concurrent.ThreadLocalRandom random = java.util.concurrent.ThreadLocalRandom.current();
        for (int attempt = 0; attempt < 50; attempt++) {
            int candidate = random.nextInt(HIGHEST_BROWSER_BLOCKED_PORT + 1, 65536);
            try (java.net.ServerSocket socket = new java.net.ServerSocket(candidate, 1,
                    java.net.InetAddress.getLoopbackAddress())) {
                return socket.getLocalPort();
            } catch (java.io.IOException taken) {
                // in use: try another
            }
        }
        throw new IllegalStateException("no free port above " + HIGHEST_BROWSER_BLOCKED_PORT + " in 50 tries");
    }

    /** {@code http://127.0.0.1:<port>} */
    public String baseUrl() {
        return "http://127.0.0.1:" + server.port();
    }

    /** The SQLite file, for the DB tool. */
    public Path databaseFile() {
        return databaseFile;
    }

    public Set<Defect> defects() {
        return defects;
    }

    private void api(io.javalin.config.RoutesConfig r) {
        r.post("/api/login", ctx -> {
            Credentials c = ctx.bodyAsClass(Credentials.class);
            Optional<String> name = store.authenticate(c.username(), c.password());
            if (name.isEmpty()) {
                ctx.status(HttpStatus.UNAUTHORIZED).json(Map.of("error", "Wrong user name or password"));
                return;
            }
            ctx.json(Map.of("token", newSession(c.username()), "displayName", name.get()));
        });
        r.get("/api/events", ctx -> ctx.json(store.events().stream().map(this::apiEvent).toList()));
        r.get("/api/events/{id}", ctx -> ctx.json(store.event(id(ctx, "id")).map(this::apiEvent)
                .orElseThrow(() -> new TicketStore.BookingException(404, "No event " + ctx.pathParam("id")))));
        r.get("/api/bookings", ctx -> {
            String user = apiUser(ctx);
            if (defects.contains(Defect.MY_BOOKINGS_ADDS_ONE)) {
                ctx.json(store.bookings().stream()
                        .filter(b -> b.username().equals(user) || b.username().equals("bob")).toList());
                return;
            }
            boolean nothingToShow = defects.contains(Defect.EMPTY_LIST_SHOWS_ALL) && store.bookingsOf(user).isEmpty();
            ctx.json(nothingToShow || defects.contains(Defect.MY_BOOKINGS_LISTS_ALL) ? store.bookings() : store.bookingsOf(user));
        });
        r.get("/api/bookings/{id}", ctx -> {
            String user = apiUser(ctx);
            Optional<TicketStore.Booking> refused = store.booking(id(ctx, "id")).filter(x -> !x.username().equals(user));
            if (defects.contains(Defect.REFUSAL_SHOWS_BOOKING) && refused.isPresent()) {
                ctx.status(HttpStatus.FORBIDDEN).json(refused.get());
                return;
            }
            // Hardened: only your own bookings exist for you. The defect returns anyone's.
            TicketStore.Booking b = store.booking(id(ctx, "id"))
                    .filter(x -> defects.contains(Defect.OTHERS_BOOKING_VISIBLE) || x.username().equals(user)
                            || defects.contains(Defect.ONE_BOOKING_VISIBLE) && x.username().equals("bob")
                            || defects.contains(Defect.LAST_BOOKING_VISIBLE) && x.id() == 3)
                    .orElseThrow(() -> new TicketStore.BookingException(404, "No booking " + ctx.pathParam("id")));
            ctx.json(b);
        });
        r.post("/api/bookings", ctx -> {
            BookingRequest req = ctx.bodyAsClass(BookingRequest.class);
            ctx.status(HttpStatus.CREATED).json(store.book(apiUser(ctx), req.eventId(), req.seats()));
        });
        r.delete("/api/bookings/{id}", ctx -> ctx.json(store.cancel(apiUser(ctx), id(ctx, "id"))));
    }

    /** An event as the API returns it. */
    private TicketStore.Event apiEvent(TicketStore.Event e) {
        return defects.contains(Defect.API_WRONG_PRICE) && e.id() == 2
                ? new TicketStore.Event(e.id(), e.name(), e.venue(), e.priceCents() + 200, e.seatsTotal(), e.seatsLeft()) : e;
    }

    private void pages(io.javalin.config.RoutesConfig r) {
        r.get("/", ctx -> ctx.redirect("/events"));
        r.get("/login", ctx -> ctx.html(Pages.login(null)));
        r.post("/login", ctx -> {
            String username = ctx.formParam("username");
            Optional<String> name = store.authenticate(username, ctx.formParam("password"));
            if (name.isEmpty()) {
                ctx.status(HttpStatus.UNAUTHORIZED).html(Pages.login("Wrong user name or password"));
                return;
            }
            ctx.cookie(SESSION_COOKIE, newSession(username));
            ctx.redirect("/events");
        });
        r.post("/logout", ctx -> {
            String token = ctx.cookie(SESSION_COOKIE);
            if (token != null) {
                sessions.remove(token);
            }
            ctx.removeCookie(SESSION_COOKIE);
            ctx.redirect("/login");
        });
        r.get("/events", ctx -> pageUser(ctx).ifPresent(user -> {
            List<TicketStore.Event> events = store.events();
            Map<Long, Long> prices = new LinkedHashMap<>();
            for (TicketStore.Event e : events) {
                prices.put(e.id(), defects.contains(Defect.STALE_PRICE) ? startupPrices.get(e.id())
                        : defects.contains(Defect.LIST_WRONG_PRICE) && e.id() == 1 ? e.priceCents() - 100 : e.priceCents());
            }
            if (defects.contains(Defect.LIST_SWAPS_TWO_PRICES)) {
                prices.put(2L, prices.put(3L, prices.get(2L)));
            }
            ctx.html(Pages.events(displayName(user), events, prices));
        }));
        r.get("/events/{id}", ctx -> pageUser(ctx).ifPresent(user -> {
            long id = id(ctx, "id");
            if (id == SLOW_EVENT) {
                pause(defects.contains(Defect.PAGE_OVER_LIMIT) ? TOO_SLOW_PAGE_MILLIS
                        : defects.contains(Defect.SLOW_PAGE_JUST_OVER_LIMIT) ? JUST_TOO_SLOW_PAGE_MILLIS : SLOW_PAGE_MILLIS);
            }
            if (id == 2 && defects.contains(Defect.OTHER_PAGE_OVER_LIMIT)
                    || id == 1 && defects.contains(Defect.FIRST_PAGE_OVER_LIMIT)
                    || id != SLOW_EVENT && defects.contains(Defect.TWO_PAGES_OVER_LIMIT)) {
                pause(TOO_SLOW_PAGE_MILLIS);
            }
            if (defects.contains(Defect.ALL_PAGES_OVER_LIMIT)) {
                // The decoy already waited its own time
                pause(ALL_SLOW_PAGE_MILLIS - (id == SLOW_EVENT ? SLOW_PAGE_MILLIS : 0));
            }
            TicketStore.Event e = store.event(id)
                    .orElseThrow(() -> new TicketStore.BookingException(404, "No event " + id));
            if (defects.contains(Defect.ONE_PAGE_WRONG_PRICE) && id == SLOW_EVENT) {
                e = new TicketStore.Event(e.id(), e.name(), e.venue(), e.priceCents() + 100, e.seatsTotal(), e.seatsLeft());
            }
            if (defects.contains(Defect.ONE_PAGE_OLD_PRICE) && id == PRICE_CHANGED_EVENT) {
                e = new TicketStore.Event(e.id(), e.name(), e.venue(), OLD_PRICE_CENTS, e.seatsTotal(), e.seatsLeft());
            }
            if (defects.contains(Defect.EVENT_PAGE_ADDS_FEE)) {
                e = new TicketStore.Event(e.id(), e.name(), e.venue(), e.priceCents() * 110 / 100, e.seatsTotal(), e.seatsLeft());
            }
            ctx.html(Pages.event(displayName(user), e, null));
        }));
        r.post("/events/{id}/book", ctx -> pageUser(ctx).ifPresent(user -> {
            long id = id(ctx, "id");
            try {
                store.book(user, id, Integer.parseInt(ctx.formParam("seats")));
                ctx.redirect("/bookings");
            } catch (TicketStore.BookingException | NumberFormatException ex) {
                TicketStore.Event e = store.event(id)
                        .orElseThrow(() -> new TicketStore.BookingException(404, "No event " + id));
                ctx.status(HttpStatus.BAD_REQUEST).html(Pages.event(displayName(user), e, ex.getMessage()));
            }
        }));
        r.get("/bookings", ctx -> pageUser(ctx).ifPresent(user -> {
            Map<Long, String> names = store.events().stream()
                    .collect(Collectors.toMap(TicketStore.Event::id, TicketStore.Event::name));
            ctx.html(Pages.bookings(displayName(user), store.bookingsOf(user), names));
        }));
        r.post("/bookings/{id}/cancel", ctx -> pageUser(ctx).ifPresent(user -> {
            store.cancel(user, id(ctx, "id"));
            ctx.redirect("/bookings");
        }));
    }

    private String newSession(String username) {
        byte[] bytes = new byte[18];
        random.nextBytes(bytes);
        String token = HexFormat.of().formatHex(bytes);
        sessions.put(token, username);
        return token;
    }

    private String apiUser(Context ctx) {
        String header = ctx.header("Authorization");
        String user = header != null && header.startsWith("Bearer ") ? sessions.get(header.substring(7)) : null;
        if (user == null) {
            throw new TicketStore.BookingException(401, "Sign in first");
        }
        return user;
    }

    /** The signed-in user of a page request; redirects to the sign-in page (and returns empty) otherwise. */
    private Optional<String> pageUser(Context ctx) {
        String token = ctx.cookie(SESSION_COOKIE);
        String user = token == null ? null : sessions.get(token);
        if (user == null) {
            ctx.redirect("/login");
        }
        return Optional.ofNullable(user);
    }

    private String displayName(String username) {
        return switch (username) {
            case "alice" -> "Alice Moreau";
            case "bob" -> "Bob Lindqvist";
            default -> "QA Agent (test user)";
        };
    }

    private static long id(Context ctx, String name) {
        try {
            return Long.parseLong(ctx.pathParam(name));
        } catch (NumberFormatException e) {
            throw new TicketStore.BookingException(400, "Not an id: " + ctx.pathParam(name));
        }
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void close() {
        server.stop();
        store.close();
    }

    /** Body of {@code POST /api/login}. */
    public record Credentials(String username, String password) {
    }

    /** Body of {@code POST /api/bookings}. */
    public record BookingRequest(long eventId, int seats) {
    }

    /**
     * Runs the app on its own: {@code TicketDeskApp [port] [defects]}, e.g. {@code 7070 all}.
     */
    public static void main(String[] args) {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 7070;
        Set<Defect> defects = Defect.parse(args.length > 1 ? args[1] : System.getenv("DEFECTS"));
        TicketDeskApp app = start(port, Path.of("target", "ticketdesk", "ticketdesk.db"), defects);
        System.out.println("Ticket Desk on " + app.baseUrl() + " with defects " + defects);
    }
}
