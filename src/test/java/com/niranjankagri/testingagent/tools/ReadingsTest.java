package com.niranjankagri.testingagent.tools;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.util.List;
import java.util.Map;

import static org.testng.Assert.assertEquals;

/** Which event a price belongs to must be certain: a wrong reading would refuse a correct claim. */
public class ReadingsTest {

    private static final List<Map<String, Object>> PRICE_ONLY = List.of(Map.of("price_cents", 5200));

    @Test
    public void aQueryForOneIdNamesTheEventItAskedFor() {
        for (String sql : List.of("SELECT price_cents FROM events WHERE id = 1", "select price_cents\n from events\n where id=1;")) {
            assertEquals(Readings.ofQuery(sql, PRICE_ONLY), List.of(Readings.of(1, Readings.PRICE, 5200)), sql);
        }
    }

    @Test
    public void rowsWithAnIdNameTheirOwnEvent() {
        List<Map<String, Object>> rows = List.of(Map.of("id", 1, "price_cents", 5200), Map.of("id", 2, "price_cents", 2500));
        for (String sql : List.of("SELECT id, price_cents FROM events", "SELECT * FROM events ORDER BY id LIMIT 5")) {
            assertEquals(Readings.ofQuery(sql, rows),
                    List.of(Readings.of(1, Readings.PRICE, 5200), Readings.of(2, Readings.PRICE, 2500)), sql);
        }
    }

    @Test
    public void seatsLeftAreReadFromTheApiAndTheDatabase() {
        List<Map<String, Object>> seats = List.of(Readings.of(3, Readings.SEATS, 0));
        assertEquals(Readings.ofQuery("SELECT seats_left FROM events WHERE id = 3", List.of(Map.of("seats_left", 0))), seats);
        assertEquals(Readings.ofApi(Map.of("id", 3, "seatsLeft", 0)), seats);
    }

    @DataProvider
    public Object[][] uncertain() {
        return new Object[][]{
                {"SELECT price_cents FROM events"},
                {"SELECT price_cents FROM events WHERE id != 1"},
                {"SELECT price_cents FROM events WHERE id = 1 OR id = 2"},
                {"SELECT seats_left AS price_cents FROM events WHERE id = 1"},
                {"SELECT MAX(price_cents) FROM events WHERE id = 1"},
                {"SELECT price_cents FROM events, bookings WHERE id = 1"},
                {"SELECT price_cents FROM events JOIN bookings ON events.id = bookings.event_id"},
                {"SELECT price_cents FROM bookings WHERE id = 1"},
        };
    }

    @Test(dataProvider = "uncertain")
    public void anUncertainEventGivesNoReading(String sql) {
        assertEquals(Readings.ofQuery(sql, PRICE_ONLY), List.of());
    }

    @Test
    public void anApiAnswerThatIsNoEventGivesNoReading() {
        assertEquals(Readings.ofApi(Map.of("id", 4, "eventId", 3, "seats", 4)), List.of());
        assertEquals(Readings.ofApi(Map.of("error", "No event 9")), List.of());
        assertEquals(Readings.ofApi(null), List.of());
    }
}
