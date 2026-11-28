package com.niranjankagri.testingagent.app;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/**
 * The defects Ticket Desk can be started with. With none of them it is the hardened build, on which a
 * good agent must report nothing. Each defect is found by a different tool, so a run that finds all four
 * has used the UI, the API and the database.
 */
public enum Defect {

    /** Booking checks the seats the event started with, not the seats left: an event can be overbooked. */
    OVERBOOKING("Booking accepts more seats than are left"),

    /** Cancelling marks the booking cancelled but never gives its seats back to the event. */
    CANCEL_KEEPS_SEATS("Cancelling does not return the seats"),

    /** The events page keeps the prices it read at start-up, so a later price change never shows there. */
    STALE_PRICE("Events page shows an old price"),

    /** Any signed-in user can read any booking by its id (insecure direct object reference). */
    OTHERS_BOOKING_VISIBLE("Another customer's booking is readable");

    private final String title;

    Defect(String title) {
        this.title = title;
    }

    /** Short human title, used in the app's banner and in the agent's expected-findings files. */
    public String title() {
        return title;
    }

    /**
     * Parses a comma-separated list such as {@code "OVERBOOKING,STALE_PRICE"}; {@code all} means every
     * defect, an empty or missing value means none (the hardened build).
     *
     * @param value list from the command line or the {@code DEFECTS} environment variable
     * @return the defects to switch on
     */
    public static Set<Defect> parse(String value) {
        if (value == null || value.isBlank() || value.equalsIgnoreCase("none")) {
            return EnumSet.noneOf(Defect.class);
        }
        if (value.equalsIgnoreCase("all")) {
            return EnumSet.allOf(Defect.class);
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
