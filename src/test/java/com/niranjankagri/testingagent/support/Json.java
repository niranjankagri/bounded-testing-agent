package com.niranjankagri.testingagent.support;

import tools.jackson.databind.json.JsonMapper;

/** JSON for test data. */
public final class Json {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private Json() {
    }

    public static String write(Object value) {
        return JSON.writeValueAsString(value);
    }
}
