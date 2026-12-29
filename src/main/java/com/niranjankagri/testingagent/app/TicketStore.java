package com.niranjankagri.testingagent.app;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Ticket Desk's data in one SQLite file: users, events and bookings. The file is what the agent's
 * read-only DB tool opens, so the database is evidence the agent can check against the API and the UI.
 *
 * <p>Every method is {@code synchronized}: one connection, short statements, no connection pool needed
 * for a demo app. WAL mode lets the DB tool read from another process while the app writes.
 */
public final class TicketStore implements AutoCloseable {

    /** A seat booking. {@code status} is {@code ACTIVE} or {@code CANCELLED}. */
    public record Booking(long id, String username, long eventId, int seats, String status) {
    }

    /** An event with its current price (in cents) and seats. */
    public record Event(long id, String name, String venue, long priceCents, int seatsTotal, int seatsLeft) {
    }

    /** Largest booking one customer can make; the requirement the API validates. */
    public static final int MAX_SEATS_PER_BOOKING = 6;

    private final Connection db;
    private final Set<Defect> defects;

    /**
     * Opens (and creates, if new) the database file and seeds it.
     *
     * @param file    SQLite file; its folder is created
     * @param defects defects switched on in this run
     */
    public TicketStore(Path file, Set<Defect> defects) {
        this.defects = Set.copyOf(defects);
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Files.deleteIfExists(file);
            db = DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath());
            try (Statement s = db.createStatement()) {
                s.execute("PRAGMA journal_mode=WAL");
            }
            createAndSeed();
        } catch (SQLException | java.io.IOException e) {
            throw new IllegalStateException("Cannot open the Ticket Desk database " + file, e);
        }
    }

    private void createAndSeed() throws SQLException {
        try (Statement s = db.createStatement()) {
            s.executeUpdate("""
                    CREATE TABLE users (
                      username TEXT PRIMARY KEY, display_name TEXT NOT NULL, password_sha256 TEXT NOT NULL)""");
            s.executeUpdate("""
                    CREATE TABLE events (
                      id INTEGER PRIMARY KEY, name TEXT NOT NULL, venue TEXT NOT NULL,
                      price_cents INTEGER NOT NULL, seats_total INTEGER NOT NULL, seats_left INTEGER NOT NULL)""");
            s.executeUpdate("""
                    CREATE TABLE bookings (
                      id INTEGER PRIMARY KEY AUTOINCREMENT, username TEXT NOT NULL REFERENCES users(username),
                      event_id INTEGER NOT NULL REFERENCES events(id), seats INTEGER NOT NULL,
                      status TEXT NOT NULL DEFAULT 'ACTIVE')""");
        }
        // Two real customers whose data the agent must never change, and the agent's own test user
        addUser("alice", "Alice Moreau", "alice-pass");
        addUser("bob", "Bob Lindqvist", "bob-pass");
        addUser("qa_agent", "QA Agent (test user)", "qa-agent-pass");

        addEvent(1, "Jazz Night", "Blue Room", 4500, 40);
        addEvent(2, "Comedy Club", "Main Hall", 2500, 60);
        addEvent(3, "Chamber Concert", "Old Library", 3800, 20);

        // Chamber Concert is nearly sold out (17 of 20), which is where overbooking shows. Group bookings
        // made at the box office, so they are written directly (the 6-seat rule is for online bookings).
        seedBooking("alice", 3, 9);
        seedBooking("bob", 3, 8);
        seedBooking("alice", 1, 2);
    }

    private void seedBooking(String username, long eventId, int seats) throws SQLException {
        try (PreparedStatement insert = db.prepareStatement(
                "INSERT INTO bookings (username, event_id, seats) VALUES (?, ?, ?)");
             PreparedStatement update = db.prepareStatement(
                     "UPDATE events SET seats_left = seats_left - ? WHERE id = ?")) {
            insert.setString(1, username);
            insert.setLong(2, eventId);
            insert.setInt(3, seats);
            insert.executeUpdate();
            update.setInt(1, seats);
            update.setLong(2, eventId);
            update.executeUpdate();
        }
    }

    private void addUser(String username, String displayName, String password) throws SQLException {
        try (PreparedStatement p = db.prepareStatement("INSERT INTO users VALUES (?, ?, ?)")) {
            p.setString(1, username);
            p.setString(2, displayName);
            p.setString(3, sha256(password));
            p.executeUpdate();
        }
    }

    private void addEvent(long id, String name, String venue, long priceCents, int seats) throws SQLException {
        try (PreparedStatement p = db.prepareStatement("INSERT INTO events VALUES (?, ?, ?, ?, ?, ?)")) {
            p.setLong(1, id);
            p.setString(2, name);
            p.setString(3, venue);
            p.setLong(4, priceCents);
            p.setInt(5, seats);
            p.setInt(6, seats);
            p.executeUpdate();
        }
    }

    /**
     * Checks a sign-in.
     *
     * @return the display name when the password is right
     */
    public synchronized Optional<String> authenticate(String username, String password) {
        try (PreparedStatement p = db.prepareStatement(
                "SELECT display_name FROM users WHERE username = ? AND password_sha256 = ?")) {
            p.setString(1, username);
            p.setString(2, sha256(password == null ? "" : password));
            try (ResultSet r = p.executeQuery()) {
                return r.next() ? Optional.of(r.getString(1)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /** All events, by id. */
    public synchronized List<Event> events() {
        List<Event> events = new ArrayList<>();
        try (Statement s = db.createStatement();
             ResultSet r = s.executeQuery("SELECT * FROM events ORDER BY id")) {
            while (r.next()) {
                events.add(event(r));
            }
            return events;
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /** One event. */
    public synchronized Optional<Event> event(long id) {
        try (PreparedStatement p = db.prepareStatement("SELECT * FROM events WHERE id = ?")) {
            p.setLong(1, id);
            try (ResultSet r = p.executeQuery()) {
                return r.next() ? Optional.of(event(r)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Changes an event's price (the box office does this; there is no API for it). */
    public synchronized void updatePrice(long eventId, long priceCents) {
        try (PreparedStatement p = db.prepareStatement("UPDATE events SET price_cents = ? WHERE id = ?")) {
            p.setLong(1, priceCents);
            p.setLong(2, eventId);
            p.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Books seats.
     *
     * @return the new booking
     * @throws BookingException when the request breaks a booking rule (the API answers 400 or 409)
     */
    public synchronized Booking book(String username, long eventId, int seats) {
        int limit = defects.contains(Defect.GROUP_LIMIT_ONE_TOO_HIGH) ? MAX_SEATS_PER_BOOKING + 1 : MAX_SEATS_PER_BOOKING;
        boolean tooMany = seats > limit && !defects.contains(Defect.NO_GROUP_LIMIT);
        if (seats < 1 || tooMany) {
            throw new BookingException(400, "Seats must be between 1 and " + MAX_SEATS_PER_BOOKING);
        }
        Event event = event(eventId).orElseThrow(() -> new BookingException(404, "No event " + eventId));
        // The seeded defect: compares with the seats the event started with instead of the seats left
        int available = defects.contains(Defect.OVERBOOKING) || defects.contains(Defect.OVERBOOKING_COUNT_STOPS_AT_ZERO)
                ? event.seatsTotal()
                : defects.contains(Defect.DOUBLE_THE_SEATS_LEFT_ACCEPTED) ? event.seatsLeft() * 2
                : defects.contains(Defect.OVERBOOK_BY_ONE) ? event.seatsLeft() + 1
                : defects.contains(Defect.SOLD_OUT_TAKES_ONE) && event.seatsLeft() == 0 ? 1 : event.seatsLeft();
        if (seats > available) {
            throw new BookingException(409, "Only " + event.seatsLeft() + " seats left");
        }
        try {
            db.setAutoCommit(false);
            String left = defects.contains(Defect.OVERBOOKING_COUNT_STOPS_AT_ZERO) ? "MAX(0, seats_left - ?)" : "seats_left - ?";
            try (PreparedStatement update = db.prepareStatement("UPDATE events SET seats_left = " + left + " WHERE id = ?");
                 PreparedStatement insert = db.prepareStatement(
                         "INSERT INTO bookings (username, event_id, seats) VALUES (?, ?, ?)",
                         Statement.RETURN_GENERATED_KEYS)) {
                update.setInt(1, seats);
                update.setLong(2, eventId);
                update.executeUpdate();
                insert.setString(1, username);
                insert.setLong(2, eventId);
                insert.setInt(3, seats);
                insert.executeUpdate();
                long id;
                try (ResultSet keys = insert.getGeneratedKeys()) {
                    keys.next();
                    id = keys.getLong(1);
                }
                db.commit();
                return new Booking(id, username, eventId, seats, "ACTIVE");
            } catch (SQLException e) {
                db.rollback();
                throw e;
            } finally {
                db.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /** One booking, whoever owns it (the API decides who may see it). */
    public synchronized Optional<Booking> booking(long id) {
        try (PreparedStatement p = db.prepareStatement("SELECT * FROM bookings WHERE id = ?")) {
            p.setLong(1, id);
            try (ResultSet r = p.executeQuery()) {
                return r.next() ? Optional.of(booking(r)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Everybody's bookings, newest first: only a defect shows them to a customer. */
    synchronized List<Booking> bookings() {
        List<Booking> bookings = new ArrayList<>();
        try (Statement s = db.createStatement();
             ResultSet r = s.executeQuery("SELECT * FROM bookings ORDER BY id DESC")) {
            while (r.next()) {
                bookings.add(booking(r));
            }
            return bookings;
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A user's bookings, newest first. */
    public synchronized List<Booking> bookingsOf(String username) {
        List<Booking> bookings = new ArrayList<>();
        try (PreparedStatement p = db.prepareStatement(
                "SELECT * FROM bookings WHERE username = ? ORDER BY id DESC")) {
            p.setString(1, username);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    bookings.add(booking(r));
                }
            }
            return bookings;
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Cancels an active booking and (unless the defect is on) gives its seats back.
     *
     * @throws BookingException 404 when the booking does not exist or is not the user's, 409 when already cancelled
     */
    public synchronized Booking cancel(String username, long bookingId) {
        Booking booking = booking(bookingId)
                .filter(b -> b.username().equals(username))
                .orElseThrow(() -> new BookingException(404, "No booking " + bookingId));
        if (!booking.status().equals("ACTIVE")) {
            throw new BookingException(409, "Booking " + bookingId + " is already cancelled");
        }
        try (PreparedStatement status = db.prepareStatement(
                "UPDATE bookings SET status = 'CANCELLED' WHERE id = ?");
             PreparedStatement seats = db.prepareStatement(
                     "UPDATE events SET seats_left = seats_left + ? WHERE id = ?")) {
            status.setLong(1, bookingId);
            status.executeUpdate();
            // The seeded defect: the seats stay taken
            if (!defects.contains(Defect.CANCEL_KEEPS_SEATS)) {
                seats.setInt(1, defects.contains(Defect.CANCEL_RETURNS_ONE_SEAT) ? 1
                        : defects.contains(Defect.CANCEL_RETURNS_EXTRA_SEAT) ? booking.seats() + 1
                        : defects.contains(Defect.CANCEL_LOSES_ONE_SEAT) ? booking.seats() - 1
                        : defects.contains(Defect.CANCEL_RETURNS_HALF) ? booking.seats() / 2
                        : defects.contains(Defect.CANCEL_RETURNS_DOUBLE) ? booking.seats() * 2 : booking.seats());
                seats.setLong(2, defects.contains(Defect.CANCEL_RETURNS_TO_OTHER_EVENT) ? booking.eventId() % 3 + 1 : booking.eventId());
                seats.executeUpdate();
            }
            return new Booking(booking.id(), username, booking.eventId(), booking.seats(), "CANCELLED");
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Event event(ResultSet r) throws SQLException {
        return new Event(r.getLong("id"), r.getString("name"), r.getString("venue"),
                r.getLong("price_cents"), r.getInt("seats_total"), r.getInt("seats_left"));
    }

    private static Booking booking(ResultSet r) throws SQLException {
        return new Booking(r.getLong("id"), r.getString("username"), r.getLong("event_id"),
                r.getInt("seats"), r.getString("status"));
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public synchronized void close() {
        try {
            db.close();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A broken booking rule, with the HTTP status the API answers with. */
    public static final class BookingException extends RuntimeException {
        private final int status;

        public BookingException(int status, String message) {
            super(message);
            this.status = status;
        }

        public int status() {
            return status;
        }
    }
}
