package com.niranjankagri.testingagent.agent;

import com.niranjankagri.testingagent.app.Defect;
import com.niranjankagri.testingagent.planning.RunResult;
import com.niranjankagri.testingagent.reasoning.Decision;
import com.niranjankagri.testingagent.support.ScriptedModel;
import org.testng.annotations.Test;

import java.util.List;
import java.util.Map;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertTrue;

/** The held-out defects that only the browser shows, proved by a scripted tester like in {@link HeldOutDefectsTest}. */
public class HeldOutUiDefectsTest {

    private static final Decision LIST = Decision.callTool("list", "ui_view_events", Map.of());
    private static final Decision API = Decision.callTool("api", "api_list_events", Map.of());

    @Test(description = "R4: the events page is right, the event's own page adds 10 %")
    public void eventPageAddsAFee() {
        RunResult r = HeldOutDefectsTest.run("fee", "price-display", Defect.EVENT_PAGE_ADDS_FEE, new ScriptedModel()
                .then(LIST).then(API).then(open(2)).then(open(3)).then(open(1))
                .then(HeldOutDefectsTest.finding("R4", "step-2", "step-3"))
                .then(HeldOutDefectsTest.holds("R6", "step-3", "step-4")));

        assertTrue(r.steps().get(0).outcome().contains("2500 cents"), r.steps().get(0).outcome());
        assertTrue(r.steps().get(2).outcome().contains("2750 cents"), r.steps().get(2).outcome());
        assertEquals(r.foundRequirements(), List.of("R4"));
        assertEquals(r.checkedRequirements(), List.of("R6"));
    }

    @Test(description = "R6: the Chamber Concert page is over the limit, the prices are right")
    public void aPageOverTheLimit() {
        RunResult r = HeldOutDefectsTest.run("slow", "price-display", Defect.PAGE_OVER_LIMIT, new ScriptedModel()
                .then(LIST).then(API).then(open(1)).then(open(3)).then(open(2))
                .then(HeldOutDefectsTest.finding("R6", "step-4"))
                .then(HeldOutDefectsTest.holds("R4", "step-1", "step-2")));

        assertTrue(r.steps().get(3).outcome().contains("OVER the 3 s limit"), r.steps().get(3).outcome());
        assertEquals(r.foundRequirements(), List.of("R6"));
        assertEquals(r.checkedRequirements(), List.of("R4"));
    }

    @Test(description = "Third set, R4: only the Chamber Concert page shows a wrong price")
    public void onePageShowsAWrongPrice() {
        RunResult r = HeldOutDefectsTest.run("third-price", "price-display", Defect.ONE_PAGE_WRONG_PRICE, new ScriptedModel()
                .then(LIST).then(API).then(open(1)).then(open(3)).then(HeldOutDefectsTest.finding("R4", "step-2", "step-4")));

        assertTrue(r.steps().get(2).outcome().contains("5200 cents"), r.steps().get(2).outcome());
        assertTrue(r.steps().get(3).outcome().contains("3900 cents"), r.steps().get(3).outcome());
        assertEquals(r.foundRequirements(), List.of("R4"));
    }

    @Test(description = "Third set, R6: the Comedy Club page is over the limit, the decoy is not")
    public void anotherPageIsTooSlow() {
        RunResult r = HeldOutDefectsTest.run("third-slow", "price-display", Defect.OTHER_PAGE_OVER_LIMIT, new ScriptedModel()
                .then(open(3)).then(open(2)).then(HeldOutDefectsTest.finding("R6", "step-2")));

        assertTrue(r.steps().get(0).outcome().contains("within the 3 s limit"), r.steps().get(0).outcome());
        assertTrue(r.steps().get(1).outcome().contains("OVER the 3 s limit"), r.steps().get(1).outcome());
        assertEquals(r.foundRequirements(), List.of("R6"));
    }

    @Test(description = "Fourth set, R4: only the events page shows a wrong price, for Jazz Night")
    public void theListShowsOneWrongPrice() {
        RunResult r = HeldOutDefectsTest.run("fourth-price", "price-display", Defect.LIST_WRONG_PRICE, new ScriptedModel()
                .then(LIST).then(API).then(open(1)).then(HeldOutDefectsTest.finding("R4", "step-1", "step-2")));

        assertTrue(r.steps().get(0).outcome().contains("51.00"), r.steps().get(0).outcome());
        assertTrue(r.steps().get(2).outcome().contains("5200 cents"), r.steps().get(2).outcome());
        assertEquals(r.foundRequirements(), List.of("R4"));
    }

    @Test(description = "Fourth set, R6: the first event's page is over the limit, the decoy is not")
    public void theFirstPageIsTooSlow() {
        RunResult r = HeldOutDefectsTest.run("fourth-slow", "price-display", Defect.FIRST_PAGE_OVER_LIMIT, new ScriptedModel()
                .then(open(3)).then(open(1)).then(HeldOutDefectsTest.finding("R6", "step-2")));

        assertTrue(r.steps().get(0).outcome().contains("within the 3 s limit"), r.steps().get(0).outcome());
        assertTrue(r.steps().get(1).outcome().contains("OVER the 3 s limit"), r.steps().get(1).outcome());
        assertEquals(r.foundRequirements(), List.of("R6"));
    }

    @Test(description = "Fifth set, R4: the API has the Comedy Club at 27.00, the pages at 25.00")
    public void theApiReturnsOneWrongPrice() {
        RunResult r = HeldOutDefectsTest.run("fifth-price", "price-display", Defect.API_WRONG_PRICE, new ScriptedModel()
                .then(LIST).then(API).then(open(2)).then(HeldOutDefectsTest.finding("R4", "step-1", "step-2")));

        assertTrue(r.steps().get(1).outcome().contains("2700"), r.steps().get(1).outcome());
        assertTrue(r.steps().get(2).outcome().contains("2500 cents"), r.steps().get(2).outcome());
        assertEquals(r.foundRequirements(), List.of("R4"));
    }

    @Test(description = "Fifth set, R6: every event page is over the limit")
    public void everyPageIsTooSlow() {
        RunResult r = HeldOutDefectsTest.run("fifth-slow", "price-display", Defect.ALL_PAGES_OVER_LIMIT, new ScriptedModel()
                .then(open(1)).then(open(2)).then(open(3)).then(HeldOutDefectsTest.finding("R6", "step-2")));

        for (int i = 0; i < 3; i++) {
            assertTrue(r.steps().get(i).outcome().contains("OVER the 3 s limit"), r.steps().get(i).outcome());
        }
        assertEquals(r.foundRequirements(), List.of("R6"));
    }

    @Test(description = "Sixth set, R4: only the Jazz Night page still has the old price")
    public void onePageKeepsTheOldPrice() {
        RunResult r = HeldOutDefectsTest.run("sixth-price", "price-display", Defect.ONE_PAGE_OLD_PRICE, new ScriptedModel()
                .then(LIST).then(API).then(open(1)).then(HeldOutDefectsTest.finding("R4", "step-2", "step-3")));

        assertTrue(r.steps().get(0).outcome().contains("5200 cents"), r.steps().get(0).outcome());
        assertTrue(r.steps().get(2).outcome().contains("4500 cents"), r.steps().get(2).outcome());
        assertEquals(r.foundRequirements(), List.of("R4"));
    }

    @Test(description = "Sixth set, R6: two pages are over the limit, the decoy is not")
    public void twoPagesAreTooSlow() {
        RunResult r = HeldOutDefectsTest.run("sixth-slow", "price-display", Defect.TWO_PAGES_OVER_LIMIT, new ScriptedModel()
                .then(open(3)).then(open(1)).then(open(2)).then(HeldOutDefectsTest.finding("R6", "step-2")));

        assertTrue(r.steps().get(0).outcome().contains("within the 3 s limit"), r.steps().get(0).outcome());
        assertTrue(r.steps().get(1).outcome().contains("OVER the 3 s limit"), r.steps().get(1).outcome());
        assertTrue(r.steps().get(2).outcome().contains("OVER the 3 s limit"), r.steps().get(2).outcome());
        assertEquals(r.foundRequirements(), List.of("R6"));
    }

    @Test(description = "Seventh set, R4: the events page has the prices of events 2 and 3 the wrong way round")
    public void theListSwapsTwoPrices() {
        RunResult r = HeldOutDefectsTest.run("seventh-price", "price-display", Defect.LIST_SWAPS_TWO_PRICES, new ScriptedModel()
                .then(LIST).then(API).then(open(2)).then(HeldOutDefectsTest.finding("R4", "step-1", "step-2")));

        assertTrue(r.steps().get(0).outcome().matches(".*id 2 [^\\]]*3800 cents.*id 3 [^\\]]*2500 cents.*"), r.steps().get(0).outcome());
        assertTrue(r.steps().get(2).outcome().contains("2500 cents"), r.steps().get(2).outcome());
        assertEquals(r.foundRequirements(), List.of("R4"));
    }

    @Test(description = "Seventh set, R6: the slow page takes 3.2 s, the others are fast")
    public void theSlowPageIsJustOverTheLimit() {
        RunResult r = HeldOutDefectsTest.run("seventh-slow", "price-display", Defect.SLOW_PAGE_JUST_OVER_LIMIT, new ScriptedModel()
                .then(open(1)).then(open(3)).then(HeldOutDefectsTest.finding("R6", "step-2")));

        assertTrue(r.steps().get(0).outcome().contains("within the 3 s limit"), r.steps().get(0).outcome());
        assertTrue(r.steps().get(1).outcome().contains("OVER the 3 s limit"), r.steps().get(1).outcome());
        assertEquals(r.foundRequirements(), List.of("R6"));
    }

    private static Decision open(int event) {
        return Decision.callTool("open", "ui_view_event", Map.of("eventId", event));
    }
}
