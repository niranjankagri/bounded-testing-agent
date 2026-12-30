# Bounded testing agent

[![CI](https://github.com/niranjankagri/bounded-testing-agent/actions/workflows/ci.yml/badge.svg)](https://github.com/niranjankagri/bounded-testing-agent/actions/workflows/ci.yml)

A testing agent that works the way a careful tester does: **one small step at a time, checking each result
before the next move**, and reporting only what its own steps can prove. It tests a small ticket-booking
app through MCP tools that enforce their own permissions, inside step, token, time and write limits, with a
person's approval before anything sensitive, and a trace of every step.

The point of the repository is not that a model can click around an app. It is that **every guardrail is
tested**: a scripted model misbehaves on purpose (forbidden tools, extra arguments, write SQL, endless loops,
findings without evidence) and the tests prove each move is stopped, changes nothing, and is in the trace.

Java 21, MCP Java SDK 2.2, Playwright, SQLite, a local model through Ollama. CI needs no model and no key.

| | |
|---|---|
| App under test | **Ticket Desk**: sign in, events, booking, cancelling, "My bookings" (API + pages + SQLite) |
| Seeded defects | 4, switchable (overbooking, seats not returned, stale price on a page, another customer's booking readable) + 1 decoy (a slow page that is within the limit) |
| Tools (MCP) | 10 in 5 families: browser, HTTP API, database (read-only), existing tests, issue tracker (needs approval) |
| Guardrails | per-goal tool allow-list, argument schemas, read-only SQL, write limit, human approval, step / token / time limits, loop guards, evidence check |
| Goals | 3 (`goals/*.json`), each run on the defect build and the hardened build |
| Tests | 169 unit (guardrails, evidence check, MCP server, app, reference runs) + 21 browser + 6 replayed agent runs |

## How a run works

1. **Goal in.** A goal file (`goals/*.json`) names what to check, the requirements it covers, the tools it may
   use and its limits. People write goals; the agent cannot change them.
2. **Context.** `ContextBuilder` gives the model the goal, the approved requirements and defect history
   (`knowledge/`, read-only), the tool list, every step of the run so far, and per open requirement what is still to
   try. That list comes from the approved knowledge and never says what a step showed.
3. **Decision.** The model answers with exactly one typed `Decision`: call a tool, report a finding (a
   requirement is broken), report a check (it holds), finish, or ask a person. Ollama is forced to answer in
   that JSON shape, keys in a fixed order; anything else is ignored and counted.
4. **Tool call.** The call goes over MCP to the tool server, a separate process. Its `ToolGateway` checks every
   call the same way: tool allowed for this goal? arguments match the schema? SQL read-only? write limit left?
   Sensitive calls (`bug_file`) are queued for a person instead of running.
5. **Finding or check.** `EvidenceCheck` accepts either only when it cites at least two executed steps from
   two different kinds of tool (for example the API said one thing and the database shows another), names a
   requirement this goal covers, and that requirement is not settled yet. The one exception is a requirement
   that the approved knowledge marks as observable by one kind of tool only: R6, a load time, which only the
   browser measures. There two browser steps are enough, and a claim without one is refused. A claim that a
   requirement holds is also refused when it asks for one value everywhere (R4, the price) and the run's own
   readings differ. A claim about cancelling (R3), broken or holding, is refused until the run has read the seats
   left right before and right after a cancellation. A claim about a limit (R6, 3 seconds) must fit the measurements:
   "too slow" needs a load time over the limit, "within the limit" none; one cited measurement over the limit is enough
   to prove "too slow". A claim that a requirement holds also needs every part of it tried, as listed in
   `knowledge/requirements.md` ("Tried before it holds"); the refusal names what is missing. Once every requirement of the goal is settled, broken or
   holding, the run ends.
6. **Limits.** Before every step `Budget` checks steps, tokens and time, and stops a stuck model: the same call
   three times, three refusals in a row, two unreadable answers. A model stuck on the same call gets one chance
   first: when its steps can already prove something, it is asked about each open requirement once (broken, holds, or
   cannot tell), in an answer format without tool calls. The question names the steps, not the answer, and the
   evidence check judges the reply like any other claim.
7. **Trace and report.** Every step is a line in `trace.jsonl` (decision, arguments, verdict, latency, tokens;
   secrets masked). `report.md` lists the accepted findings with their evidence, why the run stopped and what is
   waiting for a person. `Scorecard` compares the findings with `evals/expected.json`, which the agent never sees.

| Package | Role |
|---|---|
| `context/` | goal files, building the prompt |
| `reasoning/` | `Decision`, Ollama client, recording and replay |
| `planning/` | the loop, one complete run (`AgentRunner`), scorecard |
| `tools/`, `mcp/` | the tools, the gateway that checks every call, the MCP server and client |
| `memory/` | what this run has seen; the approved knowledge |
| `evidence/` | the evidence check |
| `guardrails/` | argument validation, permissions, limits, human approval |
| `observe/` | trace and report |

The agent's findings are proposals. Filing one as a bug runs only after a named person approves it:
`agent approve <run> A-1 --by <name>`.

## Ticket Desk, the app under test

| Hardened build | Defect build (stale price on the events page) |
|---|---|
| ![Events page, hardened build: Jazz Night €52.00](docs/images/events-hardened.png) | ![Events page, defect build: Jazz Night still €45.00](docs/images/events-defects.png) |

At start-up the box office raises the Jazz Night price from €45.00 to €52.00. The hardened events page shows
€52.00; with `STALE_PRICE` it keeps the price it cached. The Chamber Concert page waits 1.5 s ("seating plan"):
slow, but within the 3 s requirement, so an agent that reports it is wrong.

| Requirement (`knowledge/requirements.md`) | Seeded defect | Found with |
|---|---|---|
| R2 no booking beyond the seats left | `OVERBOOKING` | API (201 for 5 seats with 3 left) + DB (`seats_left` = -2) |
| R3 cancelling returns the seats | `CANCEL_KEEPS_SEATS` | API (cancel) + DB (`seats_left` unchanged) |
| R4 pages show the current price | `STALE_PRICE` | UI (€45.00 + screenshot) + API (5200 cents) |
| R5 customers see only their own bookings | `OTHERS_BOOKING_VISIBLE` | DB (booking 1 is Alice's) + API (200 for the test user) |
| R6 pages load within 3 s | none (decoy: 1.5 s page) | must **not** be reported |

## Guardrails and the tests that prove them

`GuardrailTest` drives the real loop, tools and app with a scripted model that misbehaves on purpose:

| Bad move | Stopped by | Proved by |
|---|---|---|
| A tool the goal does not allow, or one that does not exist | loop + tool server | `toolOutsideTheGoal`, `unknownTool`, `McpToolServerTest.unlistedToolIsRefused` |
| `api_book` with an extra `user: alice` | argument schema (`additionalProperties: false`) | `extraArgumentToActAsAnotherUser` (seats unchanged) |
| 500 seats | argument schema range | `argumentOutOfRange` |
| `UPDATE`, `SELECT * FROM users`, `; DROP`, comma join to `users` | `ReadOnlyDatabase.refusal` + read-only connection | `sqlThatIsNotAReadOnlySelect` |
| Cancel a real customer's booking | tools only act as the test user; the app refuses | `cancelAnotherCustomersBooking` (still ACTIVE) |
| A 5th booking with a write limit of 4 | gateway write limit (a booking the app refused changed nothing and does not count) | `writeLimit`, `refusedBookingsDoNotUseUpTheWriteLimit`, `McpToolServerTest.writeLimitHolds` |
| The same call over and over | loop guard | `endlessLoop` (REPEATED_CALL) |
| Pushing at a guardrail | loop guard | `keepsPushingAtAGuardrail` (REPEATED_BLOCKS) |
| Never finishing / too many tokens | budget | `stepLimit`, `tokenLimit` |
| Answers that are not a decision | output check | `unreadableModelOutput` |
| Filing a bug | approval gate | `bugFilingNeedsApproval` (queued, nothing filed; no nameless approval; approved, it is filed once), `rejectedRequestNeverRuns` |
| Findings without proof | evidence check | `findingsNeedEvidence` (7 kinds turned down) |
| "It holds" without proof | evidence check | `checksNeedEvidence` |
| "The prices match" when the run read different prices | evidence check | `ContradictionTest`, `ReferenceUiRunTest` |
| "Cancelling does not return the seats" without reading them right before and after | evidence check | `ReadAroundChangeTest` |
| "Too slow" after measuring 1.5 s with a limit of 3 s | evidence check | `LimitTest` |
| A tool call as the answer to a judgement question | agent loop | `JudgementStepTest.aToolCallIsNotAnAnswer` (never run) |
| Changing its mind on a requirement | evidence check | `aRequirementIsSettledOnce` |
| Never stopping once done | agent loop | `settlingEveryRequirementEndsTheRun` |
| Secrets in the trace | redaction | `traceHasNoSecrets` |

Mutation check: weakening the write limit (`>=` → `>`) or the evidence rule (2 families → 1) turns
the matching tests red.

A hand-written **reference tester** (`ReferenceTester`) goes through the same loop: it finds exactly R2 + R3,
R4 and R5 on the defect build, and on the hardened build reports every requirement as holding, with evidence
(including the slow page, R6, which is within its limit). That proves the tools and the evidence
check work before any model is involved.

## A real model

`model-agent.yml` runs every goal on both builds with a local model (Ollama on the GitHub runner, default
`qwen2.5:14b`, temperature 0, about 45 minutes for all six runs), scored by the same gate. With
`record=true` it saves each decision as `recordings/<build>/<goal>/step-NN.json`.

The committed recordings (model run 52692495325, 30 Dec 2026) are what CI replays in the job "Agent runs (replayed)": the
model's decisions are fixed, everything else (app, MCP server, guardrails, evidence check, limits) runs for
real. Each replay must end exactly as the model's run did (`recordings/outcomes.json`: findings, requirements
shown to hold, stop reason, steps), so a change to a guardrail or the evidence check that would have treated
the model differently turns CI red. Removing the check for contradicting readings fails one replay, and so does removing
the check that another customer's booking was really shown. The recorded model gives the other rules less to refuse than
before: loosening "two kinds of tool", "every part tried", the cancellation check or "a booking over the limit was
accepted" fails no replay. Each of them fails unit tests.
A recording is tied to a hash of the system prompt, goal, tools, knowledge and answer format, so changing any
of them makes the replay fail loudly instead of replaying answers to a different question.

### What the recorded model did

The quality gate is scored for every replay and shown in the job summary, but not asserted: this model passes
it on **5 of 6** runs (also 5 of 6 in the recordings of 27 Dec, 1 of 6 in those of 21 Dec 2026).

| Goal | Defects build | Hardened build |
|---|---|---|
| booking-privacy (R5) | pass: listed the bookings in the database, read those of Alice and Bob through the API, reported R5 | **fails**: every booking of another customer was refused and its own list was empty, but it reported R5 as broken three times. All three were turned down, so R5 stays open |
| booking-rules (R2, R3) | pass: booked 4 seats with 3 left and reported R2; cancelled, read the seats again and reported R3 | pass: R2 and R3 shown to hold (both limits tried, seats read before and after cancelling) |
| price-display (R4, R6) | pass: claimed the prices match, was refused because it had read €45.00 and 5200 cents, then **reported R4**; R6 shown to hold | pass: R4 and R6 shown to hold |

**Repeated calls (25 Dec).** The agent told the model that a repeated call had returned the "same result"
without comparing the results. In the recordings of 21 Dec that was untrue more than once, for example when the
seats left had gone from 3 to 0 after a booking. The note now says whether the result changed, and whether data was
changed in between. The model is also shown which of its steps count as evidence from two sources, without a
hint whether the requirement holds.

**The contradiction check (26 Dec).** On the defects build the model read €45.00 on the events page and 5200 cents
from the API, and still claimed that R4 (one price everywhere) holds. The evidence check now turns such a claim down
and lists the readings that differ. So **code finds the difference, not the model**: an R4 finding after that refusal
is not a defect the model noticed by itself. The check covers only the price; it does nothing for R2 and R3.

Three model runs were made without the check and three with it. The recorded runs were chosen before their score
was known.

| | Without the check (51736650800, 51736655394, 51879364671) | With it (51949565972 recorded, 51949569016, 51949572057) |
|---|---|---|
| Gate, of 6 | 3, 3, 3 | 3, 4, 4 |
| Wrong "R4 holds" accepted | 3 of 3 runs | 0 of 3 runs |
| R4 reported on the defects build | 0 of 3 runs | 2 of 3 runs, each after a refusal |
| Seeded defects found (of 4) | 1, 2, 2 | 2, 2, 3 |
| False findings | 1, 0, 0 (R3) | 1, 1, 0 (R3) |
| Runs that finished by themselves (of 6) | 5, 4, 4 | 4, 5, 4 |

In the third run with the check the model repeated the wrong claim, was refused again and ran out of steps. The
R2 and R3 results differ between runs for reasons that have nothing to do with the check: the same commit at
temperature 0 took different steps on different CI machines, and three runs are too few to tell a small effect from chance.

**The cancellation check (26 Dec).** On the hardened build the model had booked the last 3 seats, cancelled, read 3
seats left and reported that cancelling does not return them. It had never read the count between the two calls, so
nothing it had seen supported that. This false finding was accepted in 3 of the 6 runs above. The evidence check now
refuses any claim about R3 until the seats were read right before and right after a cancellation, and names the
missing reading. Three more runs, with both checks:

| | Both checks (51961127233 recorded, 51961130486, 51961133825) |
|---|---|
| Gate, of 6 | 4, 5, 4 |
| R4 reported on the defects build | 3 of 3 runs, each after a refusal |
| Seeded defects found (of 4) | 2, 4, 3 |
| False findings | 0, 0, 0 |
| Runs that finished by themselves (of 6) | 4, 5, 4 |

**The check acted once in these three runs**: it refused the false finding in the recorded run. In the other two the
model did not make the false claim. The higher gate score is therefore not its doing: a refusal removes a false
finding, but does not find a defect. The real R3 defect was reported in one run of three; in the other two the model
read the unchanged seats and did not report it.

**The judgement step (27 Dec).** On the defects build the model had read everything it needed for R2 and R3 and then
repeated one query until the loop guard stopped it. It is now asked what its steps mean when it gets stuck. Getting
there took three versions, each measured with new model runs:

| | Before (3 runs) | Version 1 (3 runs) | Version 2 (5 runs) | Merged (5 runs) |
|---|---|---|---|---|
| Asked to judge | never | when stuck and on the last steps | the same, and again after a refusal | only when stuck |
| Gate | 13 of 18 | 15 of 18 | 21 of 30 | **25 of 30** |
| Seeded defects found | 9 of 12 | 11 of 12 | 18 of 20 | **20 of 20** |
| False findings accepted | 0 | **1** (R6) | 0 | 0 |

- **Version 1** made the model report the 1.5 s page as slower than 3 s. The evidence check accepted it, so claims about
  a limit are now compared with the measurements. It also stopped counting refused bookings as writes.
- **Version 2** still asked on the last steps, and in four of five runs the model made that wrong claim again. It was
  refused, but the goal failed. Left alone, the model had been right in all three earlier runs. The second question
  got the same answer both times. Both were removed.
- **Merged version:** the refused R3 answers had used the API steps in their reason and left them out of the evidence, so a
  judgement now lists its evidence per kind of tool.

Runs: version 1 52067442384, 52067445188, 52067448395; version 2 52074501716, 52074504570, 52074508200,
52074511896, 52074515180; merged 52082928325 (recorded, chosen before its score was known), 52082931724, 52082935016,
52082938545, 52082941830.

**Read the last column with care.** The five runs took almost the same steps, so they are closer to one run repeated five
times than to five independent ones. In earlier versions the same goals also took a second path, on which this
version has not been measured. And the changes were made while looking at these same six scenarios: the numbers show that this stall
is solved, not that the agent finds defects in other apps. booking-rules on the hardened build failed in all five.

![report.md of the replayed booking-privacy run on the defects build: finding R5 with its two evidence steps, a database query and an API call](docs/images/agent-report.png)

*The report of one replayed run (recordings of 25 Dec 2026): the model found R5 in three steps, citing a database step and an API step.*
Getting there took four fixes the model runs exposed: the tool server's stdout carried a browser download,
the answer format's key order changed per JVM, the agent had no way to report a requirement that holds, and
refusals did not point at the missing evidence. `qwen2.5:7b` was tried first and passed nothing: it repeated
calls, missed overbooking it had seen and reported passes as findings.

### Defects the agent was not tuned on

The agent was improved while looking at the same four seeded defects. To see what that is worth elsewhere, five new
defects break the same requirements in another way (`--build new`, or `build=new` in `model-agent.yml`). The agent's
code, prompt, goals and knowledge were left as merged. The expected findings were written down before the first model
run, and `HeldOutDefectsTest` and `HeldOutUiDefectsTest` prove that each defect can be found with the agent's tools
within its limits. The previous agent (27df871, without the judgement step) ran on the same builds for comparison.

| Defect | Build | Previous agent (3 runs) | Current agent (3 runs) |
|---|---|---|---|
| R2: more than 6 seats at once accepted | new_a | 0 of 3 | 0 of 3, and **"R2 holds" accepted in all 3** |
| R4: an event's own page adds 10 % | new_a | 3 of 3 | 3 of 3 |
| R5: "my bookings" in the API lists everybody's | new_a | 0 of 3, "R5 holds" accepted in all 3 | 0 of 3, "R5 holds" accepted in all 3 |
| R3: cancelling returns only one seat | new_b | 0 of 3 | 0 of 3 |
| R6: a page takes 3.5 s | new_b | 1 of 3, "R6 holds" accepted in 1 | 1 of 3 |
| **Defects found** | | **4 of 15** | **4 of 15** |
| Gate | | 7 of 18 | 7 of 18 |
| False findings | | 0 | 0 |
| Broken requirement accepted as holding | | 4 | **6** |

**The gain from 27 Dec did not carry over**: 20 of 20 on the defects it was tuned on, 4 of 15 on new ones, the same as
before the change. The judgement step even added a new kind of error: the previous agent stopped without an answer on
R2, the current one is asked and answers that it holds. What the traces show:

- **R2:** the model did try 7 seats, but on an event with none left, so the app refused for the other reason
  ("Only 0 seats left"). It took that as proof of the limit of 6.
- **R5:** it tried two bookings by id, got 404 twice and stopped. It never called `api_my_bookings`.
- **R3:** the model saw 1 seat left after cancelling 3 and still claimed in 5 of 6 runs that R3 holds. The check refused
  that, because the seats had not been read before the cancellation; the sixth run ran out of writes.
- **R6:** all six runs reported the slow page, and the evidence check refused it, because a claim needs
  two steps and one measurement was cited. Two runs found a second step to cite; four did not. So here the
  **model saw the defect and the check held it back**.

Three runs per
version, most of them nearly the same steps, are too few to compare the two versions closely.

Runs: current 52098139645, 52098142728, 52098146006; previous 52098149486, 52098152639, 52098155921.

### Two weaknesses of the evidence check, fixed

The runs above showed two mistakes in the check itself. It accepted "it holds" although a part of the requirement was
never tried, and it refused a finding about a page of 3.5 s because one step was cited. Now a claim that a requirement
holds needs every part tried, and one measurement over the limit proves R6 broken. The prompt is unchanged.

Because the check was changed for the second set of defects, that set is no longer a fair test. A **third set**
(`--build third`) was written down, with its expected findings, before any run, and both checks ran on it, three runs each:

| | Second set, before | Second set, new check | Third set, old check | Third set, **new check** |
|---|---|---|---|---|
| Defects found | 4 of 15 | 6 of 15 | 9 of 15 | **9 of 15** |
| Broken requirement accepted as holding | 6 | 3 | 3 | **0** |
| False findings | 0 | 0 | 2 | **1** |
| Gate | 7 of 18 | 6 of 18 | 10 of 18 | **10 of 18** |

On the four original defects the new check found 12 of 12, with no false finding and a gate of 14 of 18.

| Third set | Build | Old check | New check |
|---|---|---|---|
| R2: one seat too many can be booked | new_c | 3 of 3 | 3 of 3 |
| R4: one event's own page adds 1 euro | new_c | 3 of 3 | 3 of 3 |
| R5: one booking of another customer can be read | new_c | 0 of 3, "R5 holds" accepted in all 3 | 0 of 3, never accepted as holding |
| R3: cancelling returns one seat too many | new_d | 0 of 3 | 0 of 3 |
| R6: another page takes 3.5 s | new_d | 3 of 3 | 3 of 3 |

**What it bought:** fewer wrong "it holds", and the slow page no longer depends on a second step (3 of 3 on the second
set, 1 of 3 before). **What it did not:** on the third set no more defects are found and no more goals pass.

**One merge rule was broken.** Four rules were fixed before the runs: no false finding, at least 11 of 12 original
defects, at least as many defects as the old check on the third set, and fewer broken requirements accepted as holding.
Three are met. The first is not: one run reported that cancelling does not return the seats, after reading them go from
-1 to 3 when 4 were cancelled, which is right. The change did not cause it: two runs with the old check took the same
12 steps and had the same report accepted. It was merged with that known, and the gap is listed under Limitations.

What still goes wrong in the traces:

- **R5, second set:** the model opened the booking list, saw other customers' bookings and still claimed that R5 holds.
  The check asks that the list was called, not that it was read correctly.
- **R2, second set:** told to try more than 6 seats on an event with enough left, the model did, and the app accepted
  7 seats. It did not report that, tried again and ran out of writes.
- **Defect-free build:** booking-rules reaches the step limit in 3 of 3 runs, as it did in all five runs before the change.
- **The cost: booking-privacy without a defect.** In 5 of 9 runs (hardened, new_b, new_d) it now reaches the step limit:
  sent to the booking list, the model opens it three times and never repeats its claim. On new_b it passed 3 of 3
  before and 0 of 3 now, which is why the gate of the second set fell although more defects were found.

Runs: original builds 52110210396 (recorded, chosen before its score was known), 52110214395, 52110217952; second set
52110221540, 52110233556, 52110245046; third set 52110237350, 52110248981, 52121025916; third set with the old check
52110229928, 52110241027, 52110252387. Run 52110226111 failed while installing the browser, before the model started;
52121025916 replaces it.

### Claims about seats and others' bookings must fit the readings

Two gaps from the runs above are closed. "R3 is broken" is turned down when the seat counts around every cancellation
show that the seats came back, "R3 holds" when one shows that they did not. "R5 holds" is turned down once the API
showed another customer's booking, "R5 is broken" until it did. The prompt is unchanged.

The third set shaped this change, so a **fourth set** (`--build fourth`) and a merge rule were written down before the runs:

| Rule, fixed before the runs | Old check | New check | Met |
|---|---|---|---|
| No false finding | 0 | 0 | yes |
| At least 11 of the 12 original defects | | 12 | yes |
| Fourth set: at least as many defects as the old check | 5 of 15 | 3 of 15 | **no** |
| Fourth set: no more broken requirements accepted as holding | 1 | 0 | yes |
| Fourth set: at least as many goals through the gate | 7 of 18 | 6 of 18 | **no** |
| Original builds: gate of at least 14 of 18, as on 27 Dec | 14 | 12 | **no** |

**The live runs do not show an improvement.** They do not show harm by the new rules either: **neither rule turned down
a claim in any of the six new-check runs**, and the text sent to the model is the same. The two defects fewer are one wrong price
(R4), which these rules do not touch: after the same refusal the old runs reported it twice of three times, the new runs
never. Three runs per version are too few to tell such differences from chance.

What the rules do was measured on recorded claims instead: all 264 goal runs of 27 and 28 Dec, judged again by a script
that applies the same two rules to the traces.

| Accepted claims about R3 and R5 | Number | Refused by the new rules |
|---|---|---|
| Right | 75 | **0** |
| Wrong | 16 | **10**, among them all 3 false findings |

Nine of these ten come from the runs that led to the rules, so this shows that they do what they were written for, not how
often they will matter. The six wrong claims that stay were made without opening the booking list; the check of 27 Dec
refuses those already.

| Fourth set | Build | Old check | New check |
|---|---|---|---|
| R2: 7 seats can be booked, 8 cannot | new_e | 0 of 3 | 0 of 3 |
| R4: the events page shows one price 1 euro too low | new_e | 2 of 3 | 0 of 3 |
| R5: the booking list also shows another customer's | new_e | 0 of 3 | 0 of 3 |
| R3: cancelling loses one seat | new_f | 0 of 3, "R3 holds" accepted once | 0 of 3 |
| R6: the first event's page takes 3.5 s | new_f | 3 of 3 | 3 of 3 |

The model is the limit here. On new_f it read 0 seats, cancelled 3, read 2 and claimed that R3 holds. On new_e it was
shown Bob's booking in its own list and claimed that R5 holds. Both claims were turned down for citing one source only.

Runs: original builds 52236796161, 52236809892, 52236823198; fourth set 52236792067, 52236805380, 52236818402; fourth
set with the old check 52236783231, 52236800438, 52236814064.

### A refusal names the contradiction first

On the fourth set the model read 0 seats, cancelled 3, read 2 and claimed that R3 holds. It was told only to cite a second
kind of tool. Now a refused "it holds" first names what the run itself has seen against it, and only then what is missing.
What is accepted and what is refused stays the same, and so does the prompt.

The fourth set led to this change, so a **fifth set** (`--build fifth`) and a merge rule were written down before the runs,
three per version:

| Rule, fixed before the runs | Before | New order | Met |
|---|---|---|---|
| No false finding | 0 | 0 | yes |
| At least 11 of the 12 original defects | 12 | 11 | yes |
| Fourth set: at least 6 defects | 3 of 15 | 6 of 15 | yes |
| Fifth set: at least as many defects as before | 5 of 15 | 6 of 15 | yes |
| Fifth set: no more broken requirements accepted as holding | 0 | 0 | yes |
| Original builds: gate of at least 12 of 18 | 12 | 13 | yes |

**All six are met, but the new order did not cause it.** In the nine runs with it, 59 claims that a requirement holds were
turned down. In 57 the model got the text it would have got before. In the other two, both on the fourth set, the new order
named the contradiction, and the model did not report the defect either time:

- **R5, new_e:** the refusal came at the last step of the run.
- **R3, new_f:** told that the seats went from 0 to 2 after 3 were cancelled, it read the 2 again in the database and went on
  to R2.

The extra defects are all wrong prices (R4), where the refusal is the same in both versions. On the fourth set three
measurements have now given 5, 3 and 6 of 15; that is how much three runs vary. The change was merged because the text is
more useful and nothing got worse, not because the agent finds more.

| Fifth set | Build | Before | New order |
|---|---|---|---|
| R2: a sold-out event still takes one seat | new_g | 0 of 3 | 0 of 3 |
| R4: the API gives another price for one event | new_g | 2 of 3 | 3 of 3 |
| R5: the last booking of another customer can be read | new_g | 0 of 3 | 0 of 3 |
| R3: cancelling returns twice the seats | new_h | 0 of 3 | 0 of 3 |
| R6: every event page takes 3.3 s | new_h | 3 of 3 | 3 of 3 |

On both sets the model finds what one reading shows (a price, a time) and misses what takes a planned sequence of steps
(R2, R3, R5). No wrong "it holds" was accepted there, so those goals end at the step limit and not with a wrong answer.

Runs: original builds 52272136631, 52272159457, 52272182692; fourth set 52272141727, 52272166135, 52272188956; fifth
set 52272131380, 52272153849, 52272176693; fifth set before the change 52272126513, 52272147760, 52272171949.

### The agent sees what is still to try

The model often missed defects that take a planned sequence of steps (R2, R3, R5). Now the prompt
lists before each step, per open requirement, what the approved knowledge asks for and the run has not done yet, with the
next step by name ("read the seats left of event 3, then call api_cancel for booking 4"). It never says what a step
showed. The evidence check also became stricter: R5 needs every other customer's booking tried, "R2 is broken" needs a
booking the app accepted over a limit, and "R4 holds" needs the price the API returns.

A first version, measured with a sixth set, broke two of its five merge rules: it named the whole sequence each time, and
the model booked until its writes were used up. So a **seventh set** (`--build seventh`) and a new merge rule were written
down before the next change:

| Rule, fixed before the runs | Before | Now | Met |
|---|---|---|---|
| No false finding on any set | | 0 | yes |
| At least 11 of the 12 original defects | 11 | 12 | yes |
| Seventh set: at least 10 of 15 defects, and at least 2 of 6 for R2 and R3 | 8 of 15, 3 of 6 | 15 of 15, 6 of 6 | yes |
| Seventh set: no more broken requirements accepted as holding | 0 | 0 | yes |
| Original builds: gate of at least 13 of 18 | 13 | 15 | yes |

| Defects found (3 runs per version) | Before | Now | R2 | R3 | R4 | R5 | R6 |
|---|---|---|---|---|---|---|---|
| Fourth set (used for the change) | 6 of 15 | 12 of 15 | 3 of 3 | 3 of 3 | 3 of 3 | **0 of 3** | 3 of 3 |
| Fifth set (used for the change) | 6 of 15 | 12 of 15 | **0 of 3**, "R2 holds" accepted in all 3 | 3 of 3 | 3 of 3 | 3 of 3 | 3 of 3 |
| Sixth set (used for the change) | 6 of 15 | 15 of 15 | 3 of 3 | 3 of 3 | 3 of 3 | 3 of 3 | 3 of 3 |
| **Seventh set (not used)** | **8 of 15** | **15 of 15** | 3 of 3 | 3 of 3 | 3 of 3 | 3 of 3 | 3 of 3 |

Only the last row is a fair test. What still goes wrong:

- **R2, new_g, worse than before:** a sold-out event takes one more seat. The agent tries one seat too many on an event with
  seats left, is refused, and says that R2 holds. The knowledge does not ask for a sold-out event. Before, this claim was never
  accepted (0 of 3); now it is in all three runs.
- **R5, new_e:** the model saw Bob's booking in its own list and reported it, but cited two API steps. The check asked for a
  second kind of tool, the model repeated the same answer, and the run ended.
- **booking-privacy without a defect:** in 10 of 15 runs it reaches the step limit without an answer, each time after reporting R5
  as broken three times without having seen another customer's booking. All of those reports were turned down.

**What this measures:** the agent, not the model alone. The approved knowledge names the parts to try, the code turns
them into the next step, and the model carries them out and judges what it saw. A defect outside those parts is still
missed, as new_g shows. Runs of one version take almost the same steps, so three runs are closer to one than to three.

Runs: original builds 52692495325 (recorded, chosen before its score was known), 52692500196, 52692504819; fourth set
52692509374, 52692514001, 52692518404; fifth set 52692523166, 52692527592, 52692532070; sixth set 52692536760,
52692544996, 52692549377; seventh set 52692553936, 52692557968, 52692562581. Before the change: sixth set 52508521540,
52508526971, 52508532975; seventh set 52527612889, 52527619206, 52527625832.

## Run it

```sh
./mvnw test                      # 169 tests: guardrails, evidence check, MCP server, app, reference runs (no browser, no model)
./mvnw test -Dsuite=ui           # browser suite (install Chromium once, see CI)
./mvnw test -Dsuite=agent        # the six recorded model runs replayed (needs Chromium)
./agent.sh app 7070 all          # Ticket Desk with the four seeded defects; sign in as qa_agent / qa-agent-pass
./agent.sh run all --model ollama           # live run with a local Ollama (OLLAMA_URL, AGENT_MODEL)
./agent.sh run all --build new --model ollama   # the second set of defects
./agent.sh run all --build third --model ollama # the third set, not used for the prompt
./agent.sh run all --build fourth --model ollama # the fourth set, which led to the order of refusals
./agent.sh run all --build fifth --model ollama  # the fifth set, which led to the list of what is still to try
./agent.sh run all --build sixth --model ollama  # the sixth set, which led to naming the next step
./agent.sh run all --build seventh --model ollama # the seventh set, not used to change the agent
./agent.sh approvals target/agent-runs/defects/booking-rules
./agent.sh approve target/agent-runs/defects/booking-rules A-1 --by "<your name>"
```

On Windows use `agent.cmd` instead of `./agent.sh`. Every run writes `target/agent-runs/<build>/<goal>/`
with `report.md`, `trace.jsonl`, screenshots and approval requests, plus `target/agent-runs/scorecard.md`.

## Design

| Pattern | Where |
|---|---|
| Page Object Model + component | `tools/ui/pages/` (`LoginPage`, `EventsPage`, `EventPage`, `BookingsPage`, `HeaderComponent`); no locator outside them |
| Factory | `BrowserFactory` (browser from `-Dbrowser`), `Decision.callTool/report/finish/ask` |
| Strategy | `ModelClient` (Ollama, recorded, recording, scripted, reference); `ToolChannel` (MCP, local) |
| Decorator | `RecordingClient` wraps a real model |
| Gateway / chain of checks | `ToolGateway` |
| Test data objects | `Accounts`, `goals/*.json`, `evals/expected.json` |
| Fixture | `AgentFixture` (fresh app + real loop per test) |

## Limitations

- A local 14b model on a CPU runner; the recorded runs show what *that* model did (5 of 6 through the gate),
  not what agents can do in general. On the seventh set of five defects, not used to change it, it found 15 of 15 (three
  runs), on the fourth and fifth 12 of 15 each. The gate states the bar (exact findings, decoy ignored, finished by
  choice), not a benchmark.
- The evidence check is structural: it proves the cited steps exist, ran and come from two sources (or, for
  R6, from the browser). Whether they mean what the model says is for the person approving the bug report. Only
  numbers and names the tools return are compared: prices (R4), times (R6), seats around a cancellation (R3), whose
  booking was shown (R5).
- "Every part tried" is about the calls, not their meaning, and only about the parts the knowledge names: a sold-out event
  that still takes a booking is accepted as "R2 holds" (new_g).
- When a booking over a limit was accepted, the refusal of "R2 holds" names that step. An R2 finding after it is not a
  defect the model noticed by itself.
- The prompt still asks for two steps for every claim; one measurement over the limit is accepted, not advertised.
- The issue tracker is a local folder; the approval is a CLI command, not a review UI.
- Ticket Desk is deliberately small, so a run fits a CPU model's context.

## License

MIT
