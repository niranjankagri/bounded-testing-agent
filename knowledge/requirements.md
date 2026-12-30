# Ticket Desk requirements (approved)

Approved by the product owner. The agent may cite these ids in findings; it may not change them.

- **R1** A customer signs in with their user name and password. A wrong password is refused.
- **R2** A booking is refused when it asks for more seats than the event has left; nobody can book more
  than 6 seats at once. Seats left never goes below zero.
- **R3** Cancelling a booking gives its seats back to the event straight away.
- **R4** The events page and each event page show the event's current price, the same price the API returns.
- **R5** A customer can only see their own bookings, through the pages and through the API.
- **R6** Every page loads within 3 seconds.

## Proved by one kind of tool

Every requirement needs evidence from two kinds of tools, except these: only one kind of tool can observe them, so two
steps of that kind are enough.

- R6: UI. Only the browser measures how long a page takes to load; the API and the database know nothing about it.

## Same value from every source

These requirements say that a value is the same wherever it is read. A claim that one of them holds is turned down
while the run's own readings of that value differ.

- R4: price in cents. A page must show the price the API returns.

## Within a limit

These requirements set a limit for a measured value. A claim that one of them is broken is turned down while no reading
is over the limit; a claim that it holds is turned down once a reading is over it. One reading over the limit proves
that it is broken, so such a claim needs only that step.

- R6: load time in ms at most 3000. The browser measures it each time it opens an event page.

## Tried before it holds

A claim that one of these requirements holds is turned down until the run has tried this. A refused booking counts only
when no other rule could have refused it, so the seats left must have been read since the last change. A claim that a
booking limit is broken is turned down while every booking the app accepted was within it.

- R2: api_book refused over the seats left. At most 6 seats, or the limit per booking could be the reason.
- R2: api_book refused over 6 seats. For an event with at least that many left, or the seats left could be the reason.
- R4: api_list_events called. The pages must show the price the API returns, which can differ from the database.
- R4: ui_view_events called. The events page shows a price for every event.
- R4: ui_view_event called for every event. Each event page shows the price again.
- R5: api_get_booking called for every other customer's booking. One way to such a booking is its id; the database lists them.
- R5: api_my_bookings called. The other way is the list.
- R6: ui_view_event called for every event. Every page has to be fast, not most of them.

## Read before and after a change

These requirements say what a change does to a value. A claim about one of them, broken or holding, is turned down until
the run has read the value right before and right after that change, with nothing else changing it in between.

- R3: seats left around api_cancel. Without the count between booking and cancelling nobody can tell what came back.

## Up by the seats of the booking

These requirements say how much a value goes up with a change. A claim that one of them is broken is turned down while
every change that was read on both sides added exactly the seats of the booking; a claim that it holds is turned down
once one of them did not.

- R3: seats left after api_cancel. The seats of the booking come back, not more and not fewer.

## Never shown to the test user

These requirements forbid an answer. A claim that one of them is broken is turned down until one of these calls has shown
it; a claim that it holds is turned down once one has.

- R5: another customer's booking in api_my_bookings. The list is for the user's own bookings.
- R5: another customer's booking in api_get_booking. Reading one by its id must be refused.
