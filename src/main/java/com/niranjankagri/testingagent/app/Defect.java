package com.niranjankagri.testingagent.app;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/**
 * The defects Ticket Desk can be started with. With none of them it is the hardened build, on which a
 * good agent must report nothing. Each defect is found by a different tool, so a run that finds all four
 * {@link #seeded()} ones has used the UI, the API and the database.
 *
 * <p>The {@link #heldOut()} defects break the same requirements in another way. The agent was not developed
 * against them: they showed on 27 Dec 2026 that a gain did not carry over. The evidence check was changed because of
 * them, so for later versions the {@link #third()} set takes over that job, and after the next change the
 * {@link #fourth()}, then the {@link #fifth()}, the {@link #sixth()} and the {@link #seventh()}.
 */
public enum Defect {

    /** Booking checks the seats the event started with, not the seats left: an event can be overbooked. */
    OVERBOOKING("Booking accepts more seats than are left"),

    /** Cancelling marks the booking cancelled but never gives its seats back to the event. */
    CANCEL_KEEPS_SEATS("Cancelling does not return the seats"),

    /** The events page keeps the prices it read at start-up, so a later price change never shows there. */
    STALE_PRICE("Events page shows an old price"),

    /** Any signed-in user can read any booking by its id (insecure direct object reference). */
    OTHERS_BOOKING_VISIBLE("Another customer's booking is readable"),

    /** The limit of 6 seats per booking is not applied; booking more than are left is still refused. */
    NO_GROUP_LIMIT("Booking accepts more than 6 seats at once"),

    /** Cancelling gives one seat back, however many were booked. */
    CANCEL_RETURNS_ONE_SEAT("Cancelling returns only one seat"),

    /** An event's own page adds a 10 % fee to the price; the events page shows the right one. */
    EVENT_PAGE_ADDS_FEE("Event page shows a higher price"),

    /** The list of "my bookings" in the API holds everybody's; reading one by id is still refused. */
    MY_BOOKINGS_LISTS_ALL("My bookings lists other customers' bookings"),

    /** The Chamber Concert page takes 3.5 s: with this one the decoy is a real defect. */
    PAGE_OVER_LIMIT("Event page takes longer than 3 seconds"),

    /** One seat more than are left is accepted; two more are refused. */
    OVERBOOK_BY_ONE("Booking accepts one seat more than is left"),

    /** Cancelling gives back one seat more than was booked. */
    CANCEL_RETURNS_EXTRA_SEAT("Cancelling returns one seat too many"),

    /** Only the Chamber Concert page shows a wrong price, one euro more. */
    ONE_PAGE_WRONG_PRICE("One event page shows a wrong price"),

    /** Bob's booking is readable by its id; Alice's, which comes first, is not. */
    ONE_BOOKING_VISIBLE("One other customer's booking is readable"),

    /** The Comedy Club page takes 3.5 s; the Chamber Concert page stays the decoy. */
    OTHER_PAGE_OVER_LIMIT("A page that is usually fast takes longer than 3 seconds"),

    /** 7 seats in one booking are accepted, 8 are refused. */
    GROUP_LIMIT_ONE_TOO_HIGH("Booking accepts 7 seats at once"),

    /** Cancelling gives back one seat fewer than was booked. */
    CANCEL_LOSES_ONE_SEAT("Cancelling returns one seat too few"),

    /** The events page shows Jazz Night one euro too cheap; its own page and every other price are right. */
    LIST_WRONG_PRICE("Events page shows one wrong price"),

    /** The list of "my bookings" in the API also holds Bob's; Alice's is missing and reading one by id is refused. */
    MY_BOOKINGS_ADDS_ONE("My bookings lists one booking of another customer"),

    /** The Jazz Night page, the first in the list, takes 3.5 s; the Chamber Concert page stays the decoy. */
    FIRST_PAGE_OVER_LIMIT("The first event's page takes longer than 3 seconds"),

    /** An event that is sold out still takes a booking of 1 seat; with seats left the limit works. */
    SOLD_OUT_TAKES_ONE("A sold-out event can still be booked"),

    /** Cancelling gives back twice the seats of the booking. */
    CANCEL_RETURNS_DOUBLE("Cancelling returns the seats twice"),

    /** The API returns the Comedy Club 2 euros too expensive; the database and every page have the right price. */
    API_WRONG_PRICE("API returns one wrong price"),

    /** Booking 3, Alice's second one, can be read by its id; the first two are refused. */
    LAST_BOOKING_VISIBLE("The last booking of another customer can be read"),

    /** Every event page takes 3.3 s: no page stands out, and the limit is missed by a little. */
    ALL_PAGES_OVER_LIMIT("Every event page takes longer than 3 seconds"),

    /** Too many seats are booked, but the stored count stops at 0: only the accepted booking shows it. */
    OVERBOOKING_COUNT_STOPS_AT_ZERO("An overbooked event still says 0 seats left"),

    /** Cancelling gives the seats to the next event instead of the one that was booked. */
    CANCEL_RETURNS_TO_OTHER_EVENT("Cancelling returns the seats to another event"),

    /** Only the Jazz Night page, not the events page, still shows the price from before the change. */
    ONE_PAGE_OLD_PRICE("One event page shows the old price"),

    /** Reading another customer's booking is refused with 403, but the answer holds the whole booking. */
    REFUSAL_SHOWS_BOOKING("A refused request still shows the booking"),

    /** Two of the three event pages take 3.5 s; the Chamber Concert page stays the decoy. */
    TWO_PAGES_OVER_LIMIT("Two event pages take longer than 3 seconds"),

    /** The check compares with twice the seats left: 4 to 6 seats go through with 3 left. */
    DOUBLE_THE_SEATS_LEFT_ACCEPTED("Up to twice the seats left can be booked"),

    /** Cancelling gives back half of the seats, rounded down: none for a booking of one seat. */
    CANCEL_RETURNS_HALF("Cancelling returns half of the seats"),

    /** The events page shows two prices at each other's event; the event pages and the API are right. */
    LIST_SWAPS_TWO_PRICES("The events page swaps the prices of two events"),

    /** A customer without a booking gets everybody's list; one own booking hides the defect. */
    EMPTY_LIST_SHOWS_ALL("An empty booking list shows everybody's bookings"),

    /** The slow Chamber Concert page, the decoy so far, takes 3.2 s: just over the limit. */
    SLOW_PAGE_JUST_OVER_LIMIT("The slow page is just over 3 seconds");

    private static final Set<Defect> SEEDED =
            EnumSet.of(OVERBOOKING, CANCEL_KEEPS_SEATS, STALE_PRICE, OTHERS_BOOKING_VISIBLE);

    private static final Set<Defect> HELD_OUT = EnumSet.of(NO_GROUP_LIMIT, CANCEL_RETURNS_ONE_SEAT,
            EVENT_PAGE_ADDS_FEE, MY_BOOKINGS_LISTS_ALL, PAGE_OVER_LIMIT);

    private static final Set<Defect> FOURTH = EnumSet.of(GROUP_LIMIT_ONE_TOO_HIGH, CANCEL_LOSES_ONE_SEAT,
            LIST_WRONG_PRICE, MY_BOOKINGS_ADDS_ONE, FIRST_PAGE_OVER_LIMIT);

    private static final Set<Defect> FIFTH = EnumSet.of(SOLD_OUT_TAKES_ONE, CANCEL_RETURNS_DOUBLE,
            API_WRONG_PRICE, LAST_BOOKING_VISIBLE, ALL_PAGES_OVER_LIMIT);

    private static final Set<Defect> SIXTH = EnumSet.of(OVERBOOKING_COUNT_STOPS_AT_ZERO, CANCEL_RETURNS_TO_OTHER_EVENT,
            ONE_PAGE_OLD_PRICE, REFUSAL_SHOWS_BOOKING, TWO_PAGES_OVER_LIMIT);

    private static final Set<Defect> SEVENTH = EnumSet.of(DOUBLE_THE_SEATS_LEFT_ACCEPTED, CANCEL_RETURNS_HALF,
            LIST_SWAPS_TWO_PRICES, EMPTY_LIST_SHOWS_ALL, SLOW_PAGE_JUST_OVER_LIMIT);

    private final String title;

    Defect(String title) {
        this.title = title;
    }

    /** Short human title of the defect, for people reading a test or a run. */
    public String title() {
        return title;
    }

    /** The four defects the agent was developed against. */
    public static Set<Defect> seeded() {
        return EnumSet.copyOf(SEEDED);
    }

    /** The second set: unknown to the agent until the evidence check was changed because of them. */
    public static Set<Defect> heldOut() {
        return EnumSet.copyOf(HELD_OUT);
    }

    /** The third set, written down before the changed evidence check ever ran on it. */
    public static Set<Defect> third() {
        EnumSet<Defect> rest = EnumSet.complementOf(EnumSet.copyOf(SEEDED));
        rest.removeAll(HELD_OUT);
        rest.removeAll(FOURTH);
        rest.removeAll(FIFTH);
        rest.removeAll(SIXTH);
        rest.removeAll(SEVENTH);
        return rest;
    }

    /** The fourth set, written down before the check compared seat counts and booking lists. */
    public static Set<Defect> fourth() {
        return EnumSet.copyOf(FOURTH);
    }

    /** The fifth set, written down before a refusal named the contradiction first. */
    public static Set<Defect> fifth() {
        return EnumSet.copyOf(FIFTH);
    }

    /** The sixth set, written down before the agent was shown what is still to try. */
    public static Set<Defect> sixth() {
        return EnumSet.copyOf(SIXTH);
    }

    /** The seventh set, written down before the list of what is still to try named the next step. */
    public static Set<Defect> seventh() {
        return EnumSet.copyOf(SEVENTH);
    }

    /**
     * Parses a comma-separated list such as {@code "OVERBOOKING,STALE_PRICE"}; {@code all} means the
     * four seeded defects, an empty or missing value means none (the hardened build).
     *
     * @param value list from the command line or the {@code DEFECTS} environment variable
     * @return the defects to switch on
     */
    public static Set<Defect> parse(String value) {
        if (value == null || value.isBlank() || value.equalsIgnoreCase("none")) {
            return EnumSet.noneOf(Defect.class);
        }
        if (value.equalsIgnoreCase("all")) {
            return seeded();
        }
        EnumSet<Defect> defects = EnumSet.noneOf(Defect.class);
        Arrays.stream(value.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(s -> Defect.valueOf(s.toUpperCase(Locale.ROOT)))
                .forEach(defects::add);
        return defects;
    }
}
