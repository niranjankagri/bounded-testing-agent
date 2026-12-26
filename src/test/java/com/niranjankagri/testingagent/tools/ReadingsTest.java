package com.niranjankagri.testingagent.tools;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.util.List;
import java.util.Map;

import static org.testng.Assert.assertEquals;

/** Which event a value belongs to must be certain: a reading on the wrong line would mislead the model. */
public class ReadingsTest {

    private static final List<Map<String, Object>> SEATS_ONLY = List.of(Map.of("seats_left", -5));

    @Test
    public void aQueryForOneIdNamesTheEventItAskedFor() {
        assertEquals(Readings.ofQuery("SELECT seats_left FROM events WHERE id = 3", SEATS_ONLY),
                List.of(Readings.of(3, Readings.SEATS, -5)));
        assertEquals(Readings.ofQuery("select seats_left\n from events\n where id=3;", SEATS_ONLY),
                List.of(Readings.of(3, Readings.SEATS, -5)));
    }

    @Test
    public void rowsWithAnIdNameTheirOwnEvent() {
        assertEquals(Readings.ofQuery("SELECT id, price_cents FROM events",
                        List.of(Map.of("id", 1, "price_cents", 5200), Map.of("id", 2, "price_cents", 2500))),
                List.of(Readings.of(1, Readings.PRICE, 5200), Readings.of(2, Readings.PRICE, 2500)));
    }

    @DataProvider
    public Object[][] uncertain() {
        return new Object[][]{
                {"SELECT seats_left FROM events"},
                {"SELECT seats_left FROM events WHERE id != 3"},
                {"SELECT seats_left FROM events WHERE id = 3 OR id = 1"},
                {"SELECT seats_left FROM events WHERE name = 'Jazz Night' AND id = 3 LIMIT 1"},
                {"SELECT seats_total AS seats_left FROM events WHERE id = 3"},
                {"SELECT seats_left FROM events, bookings WHERE events.id = 3"},
                {"SELECT seats_left FROM events JOIN bookings ON events.id = bookings.event_id"},
                {"SELECT seats_left FROM bookings WHERE id = 3"},
        };
    }

    @Test(dataProvider = "uncertain")
    public void anUncertainEventGivesNoReading(String sql) {
        assertEquals(Readings.ofQuery(sql, SEATS_ONLY), List.of());
    }

    @Test
    public void anApiAnswerThatIsNoEventGivesNoReading() {
        assertEquals(Readings.ofApi(Map.of("id", 4, "eventId", 3, "seats", 4, "status", "ACTIVE")), List.of());
        assertEquals(Readings.ofApi(Map.of("error", "Only 3 seats left")), List.of());
        assertEquals(Readings.ofApi(null), List.of());
    }
}
