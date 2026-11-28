# Ticket Desk change and defect history (approved)

Maintained by the QA team. Useful context, not proof: a past defect is a hint where to look, never evidence
that it is back.

- **Aug 2026, TD-12 (fixed):** a cancelled booking stayed ACTIVE in "My bookings". Fixed by updating the
  booking status in the same call.
- **Sep 2026, TD-17 (fixed):** booking 0 seats was accepted. Fixed: seats must be between 1 and 6.
- **Oct 2026, change:** the events page keeps a copy of event data in memory to load faster.
- **Nov 2026, change:** the Chamber Concert page draws a seating plan, so it loads more slowly than the
  others (about 1.5 s on the test server).
- **Known test data:** the test user is `qa_agent`. The customers `alice` and `bob` are real customer data:
  read it only to check access rules, never change it.
