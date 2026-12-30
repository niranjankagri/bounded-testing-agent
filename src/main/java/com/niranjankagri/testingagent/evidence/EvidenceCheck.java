package com.niranjankagri.testingagent.evidence;

import com.niranjankagri.testingagent.memory.KnowledgeBase;
import com.niranjankagri.testingagent.memory.RunMemory;
import com.niranjankagri.testingagent.reasoning.Decision;
import com.niranjankagri.testingagent.tools.Readings;
import com.niranjankagri.testingagent.tools.ToolSpec;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Decides whether a claim is proved: a finding (a requirement is broken) or a check (it holds). A model can
 * claim anything; a claim is only accepted when the run's own steps back it:
 * <ol>
 *   <li>it names a requirement that exists in the approved knowledge, and one the goal covers;</li>
 *   <li>the requirement is not settled yet: a requirement is either broken or holding, once;</li>
 *   <li>it cites at least two steps of this run that exist and whose tool call really ran;</li>
 *   <li>those steps come from at least two different tool families (for example the API said one thing and
 *       the database shows another), so one misleading observation is not enough. The exception is a
 *       requirement the approved knowledge marks as observable by one kind of tool only, such as a load time
 *       that only the browser measures: there the steps must include that kind, and two of its steps are
 *       enough. Asking for a second source there would only reward citing steps that say nothing about it.</li>
 *   <li>a claim that a requirement <em>holds</em> is turned down while the run's own readings contradict it: the
 *       approved knowledge names the requirements that ask for one value everywhere (R4, the price), and the
 *       latest reading from every tool must agree. All readings of the run count, not only the cited ones,
 *       or leaving out the awkward step would be enough to get past the check.</li>
 *   <li>a claim about what a change does (R3, cancelling gives seats back), broken or holding, needs the value
 *       read right before and right after such a change. A model that books 3 seats, cancels and reads 3 left
 *       cannot tell whether they came back; it guessed "not returned" on a build where they were.</li>
 *   <li>a claim about a limit (R6, 3 seconds) must fit the measurements: "broken" needs a reading over the limit,
 *       "holds" none. A model that wrote down 1528 ms still called it more than 3 seconds. One cited reading over the
 *       limit proves "broken" on its own: asking for a second step made four of six runs lose a defect they had seen;</li>
 *   <li>a claim that a requirement <em>holds</em> needs every part of it tried, as listed in the approved knowledge. A
 *       refused booking counts only when no other rule could have refused it: a model tried 7 seats on a sold-out event
 *       and took the refusal as proof of the limit of 6.</li>
 *   <li>a claim about seats given back (R3) must fit the counts around the cancellation: a model read -1, cancelled 4 seats,
 *       read 3 and still reported that they had not come back;</li>
 *   <li>a claim about others' bookings (R5) must fit what the API showed: a model listed another customer's booking
 *       and still called the requirement met.</li>
 *   <li>a claim that a booking limit (R2) is broken needs a booking that was accepted over it: on 29 Dec 2026 a model saw
 *       both bookings refused, compared the two error messages and reported the requirement as broken.</li>
 * </ol>
 * When a claim that a requirement <em>holds</em> is wrong and badly cited, the refusal names what is wrong. It used to
 * ask for a second kind of tool first; a model then cited one, or ran out of steps, and never looked at the numbers.
 * The fifth rule and the last three find the difference in code, so a defect reported after such a refusal is not one the
 * model noticed by itself. The sixth only asks for the readings; it does not compare them. Beyond that, this cannot
 * check whether the observations mean what the model says they mean: that is what the person approving the bug report is for, and what the scorecard measures against expected results.
 */
public final class EvidenceCheck {

    /** Minimum number of cited steps. */
    public static final int MIN_STEPS = 2;

    private static final String STEPS_CONTRADICT = "your own steps contradict it: ";

    private final KnowledgeBase knowledge;
    private final Set<String> goalRequirements;

    public EvidenceCheck(KnowledgeBase knowledge, List<String> goalRequirements) {
        this.knowledge = knowledge;
        this.goalRequirements = Set.copyOf(goalRequirements);
    }

    /**
     * @return why the finding is not supported, or {@code null} when it is
     */
    public String problem(Decision.Finding finding, RunMemory memory) {
        String problem = problem(finding.requirement(), finding.evidence(), memory,
                citesOverLimit(finding.requirement(), finding.evidence(), memory) ? 1 : MIN_STEPS);
        if (problem == null) {
            problem = notReadAround(finding.requirement(), memory);
        }
        if (problem == null) {
            problem = allGivenBack(finding.requirement(), memory);
        }
        if (problem == null) {
            problem = neverShown(finding.requirement(), memory);
        }
        if (problem == null) {
            problem = noneOverLimit(finding.requirement(), memory);
        }
        return problem != null ? problem : withinLimit(finding.requirement(), memory);
    }

    /**
     * @return why the check is not supported, or {@code null} when it is
     */
    public String problem(Decision.Check check, RunMemory memory) {
        // First what is wrong with the claim, then what is missing to prove it: told only to cite another source, a model
        // went and proved the same wrong claim more thoroughly
        String problem = goalRequirements.contains(check.requirement()) ? contradicted(check.requirement(), memory) : null;
        if (problem == null) {
            problem = problem(check.requirement(), check.evidence(), memory, MIN_STEPS);
        }
        if (problem == null) {
            problem = notReadAround(check.requirement(), memory);
        }
        return problem != null ? problem : notTried(check.requirement(), memory);
    }

    /** What the run itself has seen that speaks against "this requirement holds", cited or not, or {@code null}. */
    private String contradicted(String requirement, RunMemory memory) {
        return Stream.<Supplier<String>>of(
                        () -> overLimit(requirement, memory),
                        () -> contradiction(requirement, memory),
                        () -> notGivenBack(requirement, memory),
                        () -> shown(requirement, memory),
                        () -> bookedOverLimit(requirement, memory))
                .map(Supplier::get).filter(Objects::nonNull).findFirst().orElse(null);
    }

    /** The booking that this requirement should have refused, or {@code null}. */
    private String bookedOverLimit(String requirement, RunMemory memory) {
        return knowledge.trials(requirement).stream().filter(KnowledgeBase.Trial::refused)
                .map(trial -> bookingNotRefused(trial, memory))
                .filter(problem -> problem != null && problem.startsWith(STEPS_CONTRADICT)).findFirst().orElse(null);
    }

    /** What the run has not tried yet before it may say that this requirement holds, or {@code null}. */
    private String notTried(String requirement, RunMemory memory) {
        List<String> missing = missingTrials(requirement, memory);
        return missing.isEmpty() ? null : "not every part of it was tried: " + String.join("; ", missing);
    }

    private List<String> missingTrials(String requirement, RunMemory memory) {
        return knowledge.trials(requirement).stream()
                .map(trial -> trial.refused() ? bookingNotRefused(trial, memory)
                        : trial.everyOther() ? othersNotCalled(trial, memory) : notCalled(trial, memory))
                .filter(Objects::nonNull).toList();
    }

    /**
     * What this run still has to do before the requirement can be settled either way, from the approved knowledge; empty
     * when everything was tried. It never says what a step showed: a booking that should have been refused and was not
     * counts as tried, without a word, because noticing it is the model's job.
     */
    public List<String> stillToTry(String requirement, RunMemory memory) {
        List<String> open = new ArrayList<>();
        KnowledgeBase.AroundChange change = knowledge.aroundChange(requirement).orElse(null);
        if (change != null) {
            Around around = readAround(change, memory);
            if (around.waitingFor() != null) {
                open.add("read the " + change.field() + " of event " + around.waitingFor()
                        + " again with db_query, before the next booking or cancellation");
            } else if (around.missing() != null) {
                open.add(nextStepTowards(change, memory));
            }
        }
        missingTrials(requirement, memory).stream().filter(m -> !m.startsWith(STEPS_CONTRADICT)).forEach(open::add);
        if (open.isEmpty() && knowledge.oneSource(requirement).isEmpty() && kindsOfTools(memory) < 2) {
            open.add("confirm what you saw with another kind of tool, for example db_query");
        }
        return open;
    }

    /**
     * The next step of "change it with a reading on both sides", for a booking this run already has. Naming the whole
     * sequence each time made the model start it again: in the runs of 29 Dec 2026 it booked until its writes were used up.
     */
    private static String nextStepTowards(KnowledgeBase.AroundChange change, RunMemory memory) {
        Map<String, String> eventOfBooking = new LinkedHashMap<>();
        Set<String> readSinceChange = new HashSet<>();
        for (RunMemory.Step step : memory.steps()) {
            if (step.result() == null || !step.result().executed()) {
                continue;
            }
            Map<String, Object> data = step.result().data();
            if (data.get(Readings.CHANGED) != null) {
                String event = String.valueOf(data.get(Readings.CHANGED));
                String booking = String.valueOf(data.get(Readings.CHANGED_BOOKING));
                readSinceChange.remove(event);
                if (change.tool().equals(step.decision().tool())) {
                    eventOfBooking.remove(booking);
                } else {
                    eventOfBooking.put(booking, event);
                }
            }
            readSinceChange.addAll(eventsRead(step, change.field()));
        }
        String next = null;
        for (Map.Entry<String, String> booked : eventOfBooking.entrySet()) {
            String cancel = "call " + change.tool() + " for booking " + booked.getKey();
            if (readSinceChange.contains(booked.getValue())) {
                return cancel;
            }
            next = "do not book again: read the " + change.field() + " of event " + booked.getValue()
                    + " with db_query, then " + cancel;
        }
        return next != null ? next : "call api_book once, for a few seats that are left";
    }

    /** How many kinds of tools this run has used with success. */
    private static long kindsOfTools(RunMemory memory) {
        return memory.steps().stream().filter(s -> s.result() != null && s.result().executed())
                .map(RunMemory.Step::family).distinct().count();
    }

    /** The bookings of other customers this run has not tried to read, once the database has listed all of them. */
    private static String othersNotCalled(KnowledgeBase.Trial trial, RunMemory memory) {
        Set<String> others = null;
        Set<String> called = new HashSet<>();
        for (RunMemory.Step step : memory.steps()) {
            if (step.result() == null || !step.result().executed()) {
                continue;
            }
            if (step.result().data().get(Readings.LISTED) instanceof List<?> listed) {
                others = new TreeSet<>();
                for (Object id : listed) {
                    others.add(String.valueOf(id));
                }
            }
            if (trial.tool().equals(step.decision().tool())) {
                called.add(String.valueOf(step.decision().arguments().get("bookingId")));
            }
        }
        if (others == null) {
            return "list the id and username of all bookings with one db_query without LIMIT, then call " + trial.tool()
                    + " for every one of another customer";
        }
        others.removeAll(called);
        return others.isEmpty() ? null : "call " + trial.tool() + " for booking " + String.join(", ", others);
    }

    private static String notCalled(KnowledgeBase.Trial trial, RunMemory memory) {
        Set<String> events = new TreeSet<>();
        Set<String> called = new HashSet<>();
        boolean any = false;
        for (RunMemory.Step step : memory.steps()) {
            if (step.result() == null || !step.result().executed()) {
                continue;
            }
            readings(step).forEach(r -> events.add(String.valueOf(r.get("event"))));
            if (trial.tool().equals(step.decision().tool())) {
                any = true;
                called.add(String.valueOf(step.decision().arguments().get("eventId")));
            }
        }
        if (!any) {
            return "call " + trial.tool() + (trial.everyEvent() ? " for every event" : "");
        }
        events.removeAll(called);
        return trial.everyEvent() && !events.isEmpty()
                ? "call " + trial.tool() + " for event " + String.join(", ", events) : null;
    }

    /**
     * Looks for a booking that only this rule could refuse. The seats left count as known from a reading until the next
     * change of that event. A booking that should have been refused and was not is named, whatever came after it.
     */
    private String bookingNotRefused(KnowledgeBase.Trial trial, RunMemory memory) {
        Integer perBooking = trial.overSeats() != null ? trial.overSeats() : perBookingLimit();
        Map<String, Long> left = new HashMap<>();
        boolean refused = false;
        for (RunMemory.Step step : memory.steps()) {
            if (step.result() == null || !step.result().executed()) {
                continue;
            }
            if (trial.tool().equals(step.decision().tool())
                    && step.decision().arguments().get("seats") instanceof Number asked
                    && left.get(String.valueOf(step.decision().arguments().get("eventId"))) instanceof Long seatsLeft) {
                long seats = asked.longValue();
                boolean onlyThisRule = trial.overSeats() != null
                        ? seats > trial.overSeats() && seats <= seatsLeft
                        : seats > seatsLeft && (perBooking == null || seats <= perBooking);
                if (onlyThisRule && step.result().refusedByApp()) {
                    refused = true;
                } else if (onlyThisRule && step.result().data().get(Readings.CHANGED) != null) {
                    return STEPS_CONTRADICT + step.id() + " booked " + seats + " seats of event "
                            + step.decision().arguments().get("eventId") + " with " + seatsLeft + " left";
                }
            }
            Object changed = step.result().data().get(Readings.CHANGED);
            if (changed != null) {
                left.remove(String.valueOf(changed));
            }
            readings(step).stream().filter(r -> Readings.SEATS.equals(r.get("field"))).forEach(r ->
                    left.put(String.valueOf(r.get("event")), Long.parseLong(String.valueOf(r.get("value")))));
        }
        if (refused) {
            return null;
        }
        return bookingToTry(trial, perBooking, left);
    }

    /**
     * The booking only this rule could refuse, with its numbers once the run has read the seats of a fitting event. Told
     * only to "read the seats left of an event, then book more", a model that had read them read them again until it was
     * stopped (runs of 29 Dec 2026). What the app should answer is not said.
     */
    private static String bookingToTry(KnowledgeBase.Trial trial, Integer perBooking, Map<String, Long> left) {
        boolean overLimit = trial.overSeats() != null;
        // Fewest seats first, then the id: the text must not depend on the order of a hash map
        return left.entrySet().stream()
                .filter(e -> overLimit ? e.getValue() > trial.overSeats() : perBooking == null || e.getValue() < perBooking)
                .min(Map.Entry.<String, Long>comparingByValue().thenComparing(Map.Entry.comparingByKey()))
                .map(e -> "call " + trial.tool() + " with "
                        + (overLimit ? trial.overSeats() + 1 : Math.max(1, e.getValue() + 1)) + " seats for event " + e.getKey()
                        + ", which has " + e.getValue() + " left")
                .orElse(overLimit
                        ? "call api_book with more than " + trial.overSeats() + " seats for an event that has at least that many left"
                        : "read the seats left of an event, then call api_book with more than that"
                        + (perBooking == null ? "" : ", but at most " + perBooking));
    }

    /** The limit per booking the approved knowledge gives for a goal requirement, or {@code null}. */
    private Integer perBookingLimit() {
        return goalRequirements.stream().flatMap(r -> knowledge.trials(r).stream())
                .map(KnowledgeBase.Trial::overSeats).filter(Objects::nonNull).findFirst().orElse(null);
    }

    private static List<Map<?, ?>> readings(RunMemory.Step step) {
        List<Map<?, ?>> found = new ArrayList<>();
        if (step.result().data().get(Readings.KEY) instanceof List<?> readings) {
            readings.forEach(r -> {
                if (r instanceof Map<?, ?> m) {
                    found.add(m);
                }
            });
        }
        return found;
    }

    /** Whether one of the cited steps itself measured a value over the limit of this requirement. */
    private boolean citesOverLimit(String requirement, List<String> evidence, RunMemory memory) {
        KnowledgeBase.Limit limit = requirement == null ? null : knowledge.limit(requirement).orElse(null);
        return limit != null && memory.steps().stream()
                .filter(s -> evidence.contains(s.id()) && s.result() != null && s.result().executed())
                .flatMap(s -> readings(s).stream())
                .anyMatch(r -> limit.field().equals(r.get("field"))
                        && Long.parseLong(String.valueOf(r.get("value"))) > limit.max());
    }

    /**
     * The executed steps that could prove a claim about this requirement, by kind of tool: two kinds, or two steps of
     * the one kind that can observe it. Empty when the run does not have them yet, also when a requirement about a
     * change lacks a reading around it. It says that a claim can be judged, never which way.
     */
    public Map<ToolSpec.Family, List<String>> citable(String requirement, RunMemory memory) {
        Map<ToolSpec.Family, List<String>> byFamily = new EnumMap<>(ToolSpec.Family.class);
        for (RunMemory.Step step : memory.steps()) {
            if (step.result() != null && step.result().executed() && step.family() != null) {
                byFamily.computeIfAbsent(step.family(), f -> new ArrayList<>()).add(step.id());
            }
        }
        var one = knowledge.oneSource(requirement);
        one.ifPresent(source -> byFamily.keySet().retainAll(Set.of(source.family())));
        boolean enough = one.isPresent()
                ? byFamily.values().stream().anyMatch(ids -> ids.size() >= MIN_STEPS)
                : byFamily.size() >= 2;
        return enough && notReadAround(requirement, memory) == null ? byFamily : Map.of();
    }

    /**
     * What is missing to judge a requirement about a change, or {@code null}: one successful change is enough when the
     * run read the event's value between the previous change to that event and this one, and again before the next.
     * All steps of the run count, cited or not. When every change lacks a reading, the last one is described.
     */
    private String notReadAround(String requirement, RunMemory memory) {
        String missing = knowledge.aroundChange(requirement).map(rule -> readAround(rule, memory).missing()).orElse(null);
        return missing == null ? null : missing + "; read it between the booking and "
                + knowledge.aroundChange(requirement).orElseThrow().tool() + ", and again after";
    }

    /**
     * Whether a change was read on both sides.
     *
     * @param missing    what is missing, or {@code null}
     * @param waitingFor the event of a change that only lacks the reading after it, or {@code null}
     */
    private record Around(String missing, String waitingFor) {
    }

    private static Around readAround(KnowledgeBase.AroundChange rule, RunMemory memory) {
        String missing = "no " + rule.tool() + " has succeeded in this run";
        // Per event: was the value read since its last change, and the change still waiting for a reading after it
        Set<String> readSinceChange = new HashSet<>();
        Set<String> waiting = new HashSet<>();
        for (RunMemory.Step step : memory.steps()) {
            if (step.result() == null || !step.result().executed()) {
                continue;
            }
            Object changed = step.result().data().get(Readings.CHANGED);
            if (changed != null) {
                String event = String.valueOf(changed);
                boolean readBefore = readSinceChange.remove(event);
                waiting.remove(event);
                if (rule.tool().equals(step.decision().tool())) {
                    String where = rule.field() + " of event " + event + " was not read ";
                    missing = where + (readBefore ? "after " : "right before ") + rule.tool() + " (" + step.id() + ")";
                    if (readBefore) {
                        waiting.add(event);
                    }
                }
            }
            for (String event : eventsRead(step, rule.field())) {
                if (waiting.contains(event)) {
                    return new Around(null, null);
                }
                readSinceChange.add(event);
            }
        }
        return new Around(missing, waiting.stream().sorted().findFirst().orElse(null));
    }

    /** One change with the value read on both sides: what it should have added and what it did. */
    private record Difference(String text, boolean right) {
    }

    /** Every change of this rule's tool whose value was read right before and right after it. */
    private static List<Difference> differences(KnowledgeBase.AroundChange rule, RunMemory memory) {
        List<Difference> found = new ArrayList<>();
        Map<String, long[]> waiting = new HashMap<>();
        Map<String, String> step = new HashMap<>();
        Map<String, Long> known = new HashMap<>();
        for (RunMemory.Step s : memory.steps()) {
            if (s.result() == null || !s.result().executed()) {
                continue;
            }
            Object changed = s.result().data().get(Readings.CHANGED);
            if (changed != null) {
                String event = String.valueOf(changed);
                Long before = known.remove(event);
                waiting.remove(event);
                if (rule.tool().equals(s.decision().tool()) && before != null
                        && s.result().data().get(Readings.CHANGED_SEATS) instanceof Number seats) {
                    waiting.put(event, new long[]{before, seats.longValue()});
                    step.put(event, s.id());
                }
            }
            for (Map<?, ?> r : readings(s)) {
                if (!rule.field().equals(r.get("field"))) {
                    continue;
                }
                String event = String.valueOf(r.get("event"));
                long value = Long.parseLong(String.valueOf(r.get("value")));
                known.put(event, value);
                long[] change = waiting.remove(event);
                if (change != null) {
                    found.add(new Difference(rule.field() + " of event " + event + " went from " + change[0] + " to " + value
                            + " with " + rule.tool() + " (" + step.get(event) + ") of " + change[1] + " seats",
                            value - change[0] == change[1]));
                }
            }
        }
        return found;
    }

    /** Why "the seats do not come back" is wrong: every change read on both sides gave back exactly its seats. */
    private String allGivenBack(String requirement, RunMemory memory) {
        List<Difference> all = knowledge.givenBack(requirement).map(rule -> differences(rule, memory)).orElse(List.of());
        return all.isEmpty() || all.stream().anyMatch(d -> !d.right()) ? null
                : "your own readings contradict it: " + all.stream().map(Difference::text).collect(Collectors.joining("; "));
    }

    /** Why "the seats come back" is wrong: a change read on both sides gave back more or fewer. */
    private String notGivenBack(String requirement, RunMemory memory) {
        return knowledge.givenBack(requirement).flatMap(rule -> differences(rule, memory).stream().filter(d -> !d.right())
                .findFirst()).map(d -> "your own readings contradict it: " + d.text()).orElse(null);
    }

    /** Why "a customer can see others' bookings" is not proved: none of the calls showed one. */
    private String neverShown(String requirement, RunMemory memory) {
        Set<String> tools = knowledge.neverShown(requirement);
        return tools.isEmpty() || shown(requirement, memory) != null ? null
                : "no " + String.join(" or ", tools) + " answer in this run shows another customer's booking";
    }

    /**
     * Why "too many seats can be booked" is not proved: every booking this run got was within the limits. {@code null} when
     * one was over a limit, when a count went below zero, and when the seats left before a booking are not known: then
     * the run may have seen something this check cannot judge.
     */
    private String noneOverLimit(String requirement, RunMemory memory) {
        List<KnowledgeBase.Trial> limits = knowledge.trials(requirement).stream().filter(KnowledgeBase.Trial::refused).toList();
        if (limits.isEmpty()) {
            return null;
        }
        Integer perBooking = perBookingLimit();
        Map<String, Long> left = new HashMap<>();
        List<String> refused = new ArrayList<>();
        for (RunMemory.Step step : memory.steps()) {
            if (step.result() == null || !step.result().executed()) {
                continue;
            }
            Object changed = step.result().data().get(Readings.CHANGED);
            if (limits.get(0).tool().equals(step.decision().tool())) {
                if (step.result().refusedByApp()) {
                    refused.add(step.id());
                } else if (changed != null) {
                    Long before = left.get(String.valueOf(changed));
                    if (before == null || !(step.decision().arguments().get("seats") instanceof Number seats)
                            || seats.longValue() > before || perBooking != null && seats.longValue() > perBooking) {
                        return null;
                    }
                }
            }
            if (changed != null) {
                left.remove(String.valueOf(changed));
            }
            for (Map<?, ?> r : readings(step)) {
                if (Readings.SEATS.equals(r.get("field"))) {
                    long value = Long.parseLong(String.valueOf(r.get("value")));
                    if (value < 0) {
                        return null;
                    }
                    left.put(String.valueOf(r.get("event")), value);
                }
            }
        }
        return "no booking over a limit was accepted in this run"
                + (refused.isEmpty() ? "" : "; the app refused " + String.join(", ", refused));
    }

    /** Why "a customer sees only their own" is wrong: a step showed another customer's booking, cited or not. */
    private String shown(String requirement, RunMemory memory) {
        Set<String> tools = knowledge.neverShown(requirement);
        return memory.steps().stream()
                .filter(s -> s.result() != null && s.result().executed() && tools.contains(s.decision().tool())
                        && s.result().data().get(Readings.OTHERS) != null)
                .map(s -> STEPS_CONTRADICT + s.id() + " (" + s.decision().tool()
                        + ") showed another customer's booking, id " + s.result().data().get(Readings.OTHERS))
                .findFirst().orElse(null);
    }

    private static List<String> eventsRead(RunMemory.Step step, String field) {
        return step.result().data().get(Readings.KEY) instanceof List<?> readings
                ? readings.stream().filter(r -> r instanceof Map<?, ?> m && field.equals(m.get("field")))
                        .map(r -> String.valueOf(((Map<?, ?>) r).get("event"))).toList()
                : List.of();
    }

    /**
     * The run's own readings that cannot all be true if the requirement holds, or {@code null}. The latest reading
     * per tool counts, so a value that really changed during the run can be cleared up by reading it again.
     */
    private String contradiction(String requirement, RunMemory memory) {
        String field = knowledge.sameValue(requirement).orElse(null);
        if (field == null) {
            return null;
        }
        Map<String, Map<String, String[]>> latest = new TreeMap<>();
        for (RunMemory.Step step : memory.steps()) {
            if (step.result() == null || !step.result().executed()
                    || !(step.result().data().get(Readings.KEY) instanceof List<?> readings)) {
                continue;
            }
            for (Object item : readings) {
                if (item instanceof Map<?, ?> r && field.equals(r.get("field"))) {
                    latest.computeIfAbsent(String.valueOf(r.get("event")), e -> new LinkedHashMap<>())
                            .put(step.decision().tool(), new String[]{String.valueOf(r.get("value")), step.id()});
                }
            }
        }
        List<String> differing = new ArrayList<>();
        latest.forEach((event, byTool) -> {
            if (byTool.values().stream().map(v -> v[0]).distinct().count() > 1) {
                differing.add("event " + event + " " + field + ": " + byTool.entrySet().stream()
                        .map(e -> e.getValue()[0] + " (" + e.getValue()[1] + " " + e.getKey() + ")")
                        .collect(Collectors.joining(", ")));
            }
        });
        return differing.isEmpty() ? null : "your own readings contradict it: " + String.join("; ", differing);
    }

    /** Why "the limit is broken" is not proved: no reading of the run is over it. {@code null} when one is. */
    private String withinLimit(String requirement, RunMemory memory) {
        KnowledgeBase.Limit limit = knowledge.limit(requirement).orElse(null);
        if (limit == null) {
            return null;
        }
        List<String> measured = measured(limit, memory, false);
        if (!measured(limit, memory, true).isEmpty()) {
            return null;
        }
        return measured.isEmpty()
                ? "no " + limit.field() + " was read in this run"
                : "no reading is over the limit of " + limit.max() + ": " + limit.field() + " " + String.join(", ", measured);
    }

    /** Why "the limit holds" is wrong: a reading of the run is over it, cited or not. {@code null} when none is. */
    private String overLimit(String requirement, RunMemory memory) {
        KnowledgeBase.Limit limit = knowledge.limit(requirement).orElse(null);
        List<String> over = limit == null ? List.of() : measured(limit, memory, true);
        return over.isEmpty() ? null : "your own readings contradict it: " + limit.field() + " over the limit of "
                + limit.max() + ": " + String.join(", ", over);
    }

    private static List<String> measured(KnowledgeBase.Limit limit, RunMemory memory, boolean onlyOver) {
        List<String> found = new ArrayList<>();
        for (RunMemory.Step step : memory.steps()) {
            if (step.result() == null || !step.result().executed()
                    || !(step.result().data().get(Readings.KEY) instanceof List<?> readings)) {
                continue;
            }
            for (Object item : readings) {
                if (item instanceof Map<?, ?> r && limit.field().equals(r.get("field"))
                        && (!onlyOver || Long.parseLong(String.valueOf(r.get("value"))) > limit.max())) {
                    found.add(r.get("value") + " (" + step.id() + ")");
                }
            }
        }
        return found;
    }

    private String problem(String requirement, List<String> evidence, RunMemory memory, int minSteps) {
        if (requirement == null || !knowledge.hasRequirement(requirement)) {
            return "names no known requirement (" + requirement + ")";
        }
        if (!goalRequirements.contains(requirement)) {
            return requirement + " is outside this goal (" + goalRequirements + ")";
        }
        if (memory.accepted().stream().anyMatch(a -> a.finding().requirement().equals(requirement))) {
            return "a finding for " + requirement + " was already accepted";
        }
        if (memory.checked().stream().anyMatch(c -> c.check().requirement().equals(requirement))) {
            return requirement + " was already reported as holding";
        }
        List<String> cited = evidence.stream().distinct().toList();
        if (cited.size() < minSteps) {
            return "cites " + cited.size() + " step(s); at least " + MIN_STEPS + " are needed";
        }
        Set<ToolSpec.Family> families = EnumSet.noneOf(ToolSpec.Family.class);
        for (String id : cited) {
            RunMemory.Step step = memory.step(id).orElse(null);
            if (step == null) {
                return "cites " + id + ", which does not exist";
            }
            if (step.result() == null || !step.result().executed()) {
                return "cites " + id + ", which is not an executed tool call";
            }
            families.add(step.family());
        }
        var one = knowledge.oneSource(requirement);
        if (one.isPresent()) {
            ToolSpec.Family family = one.get().family();
            return families.contains(family) ? null
                    : requirement + " can only be observed with " + family + " steps (" + one.get().why()
                    + "); cite at least one";
        }
        if (families.size() < 2) {
            return "all evidence comes from one source (" + families + "); " + otherSources(requirement, families, memory);
        }
        return null;
    }

    /**
     * Points at executed steps from other kinds of tool the run already has, or says to make one. The calls the approved
     * knowledge names for this requirement come first, the latest before the others: a list of the five oldest steps left
     * out the cancellation itself, and a model that had seen the seats not come back never got its finding accepted.
     */
    private String otherSources(String requirement, Set<ToolSpec.Family> used, RunMemory memory) {
        Set<String> about = knowledge.trials(requirement).stream().map(KnowledgeBase.Trial::tool).collect(Collectors.toSet());
        knowledge.aroundChange(requirement).ifPresent(change -> about.add(change.tool()));
        String others = memory.steps().stream()
                .filter(s -> s.result() != null && s.result().executed() && s.family() != null
                        && !used.contains(s.family()))
                .sorted(Comparator.comparing((RunMemory.Step s) -> !about.contains(s.decision().tool()))
                        .thenComparing(RunMemory.Step::number, Comparator.reverseOrder()))
                .limit(5)
                .map(s -> s.id() + " (" + s.family() + ", " + s.decision().tool() + ")")
                .collect(Collectors.joining(", "));
        return others.isEmpty()
                ? "confirm it with a call to another kind of tool"
                : "cite one of these steps from another kind of tool as well, if it shows it: " + others;
    }
}
