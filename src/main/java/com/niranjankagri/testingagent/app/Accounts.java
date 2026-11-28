package com.niranjankagri.testingagent.app;

/**
 * The seeded accounts as test data objects. These are the demo app's own seed values (see
 * {@link TicketStore}), not real credentials. The agent's tools only ever sign in as {@link #QA_AGENT};
 * the two customers exist so the agent has someone else's data it must not touch.
 */
public record Accounts(String username, String password, String displayName) {

    /** The agent's isolated test user: every write the agent makes is on this account. */
    public static final Accounts QA_AGENT = new Accounts("qa_agent", "qa-agent-pass", "QA Agent (test user)");
    public static final Accounts ALICE = new Accounts("alice", "alice-pass", "Alice Moreau");
    public static final Accounts BOB = new Accounts("bob", "bob-pass", "Bob Lindqvist");
}
