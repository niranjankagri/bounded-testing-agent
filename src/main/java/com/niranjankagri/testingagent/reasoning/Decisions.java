package com.niranjankagri.testingagent.reasoning;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** Reads a model's JSON answer into a {@link Decision}; anything that does not fit is "no decision". */
public final class Decisions {

    static final JsonMapper JSON = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    private Decisions() {
    }

    /**
     * @return the decision, or {@code null} when the text is not a usable decision (the loop counts these
     *         and stops the run after two in a row)
     */
    public static Decision parse(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            Decision d = JSON.readValue(text.strip(), Decision.class);
            if (d.action() == null) {
                return null;
            }
            return switch (d.action()) {
                case CALL_TOOL -> d.tool() == null || d.tool().isBlank() ? null : d;
                case REPORT_FINDING -> d.finding() == null ? null : d;
                case REPORT_CHECKED -> d.check() == null ? null : d;
                case FINISH, ASK_CLARIFICATION -> d;
            };
        } catch (RuntimeException e) {
            return null;
        }
    }
}
