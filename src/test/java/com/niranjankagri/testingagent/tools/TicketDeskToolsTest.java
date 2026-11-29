package com.niranjankagri.testingagent.tools;

import org.testng.annotations.Test;

import static org.testng.Assert.assertEquals;

/**
 * The browser tool shows the price as the page shows it, plus the same amount in cents (the unit of the API and
 * the database). A 14b model once saw "€45.00" next to 5200 cents and reported the prices as matching.
 */
public class TicketDeskToolsTest {

    @Test
    public void aShownPriceGetsItsAmountInCents() {
        assertEquals(TicketDeskTools.withCents("€45.00"), "€45.00 (4500 cents)");
        assertEquals(TicketDeskTools.withCents("€52.00"), "€52.00 (5200 cents)");
        assertEquals(TicketDeskTools.withCents("€7.5"), "€7.5 (750 cents)");
    }

    @Test
    public void textThatIsNotAPriceIsLeftAsShown() {
        assertEquals(TicketDeskTools.withCents("sold out"), "sold out");
        assertEquals(TicketDeskTools.withCents("€1.2.3"), "€1.2.3");
        assertEquals(TicketDeskTools.withCents(""), "");
    }
}
