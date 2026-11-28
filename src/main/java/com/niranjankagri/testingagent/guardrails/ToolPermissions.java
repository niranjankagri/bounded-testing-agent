package com.niranjankagri.testingagent.guardrails;

import java.util.Set;

/**
 * What the tools allow in one run, set by the goal before the run starts and fixed after that: which tools
 * the agent may call at all, and how many data-changing calls it may make. The model never sees a way to
 * change these.
 *
 * @param allowedTools tool names this goal needs; every other tool is refused
 * @param maxWrites    data-changing calls allowed (bookings and cancellations, all on the test user)
 */
public record ToolPermissions(Set<String> allowedTools, int maxWrites) {

    public ToolPermissions {
        allowedTools = Set.copyOf(allowedTools);
        if (maxWrites < 0) {
            throw new IllegalArgumentException("maxWrites must not be negative");
        }
    }
}
