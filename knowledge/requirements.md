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
is over the limit; a claim that it holds is turned down once a reading is over it.

- R6: load time in ms at most 3000. The browser measures it each time it opens an event page.

## Read before and after a change

These requirements say what a change does to a value. A claim about one of them, broken or holding, is turned down until
the run has read the value right before and right after that change, with nothing else changing it in between.

- R3: seats left around api_cancel. Without the count between booking and cancelling nobody can tell what came back.
