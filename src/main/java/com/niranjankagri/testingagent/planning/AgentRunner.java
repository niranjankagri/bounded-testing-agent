package com.niranjankagri.testingagent.planning;

import com.niranjankagri.testingagent.app.Defect;
import com.niranjankagri.testingagent.app.TicketDeskApp;
import com.niranjankagri.testingagent.context.Goal;
import com.niranjankagri.testingagent.guardrails.ApprovalGate;
import com.niranjankagri.testingagent.guardrails.ToolPermissions;
import com.niranjankagri.testingagent.mcp.McpToolChannel;
import com.niranjankagri.testingagent.memory.KnowledgeBase;
import com.niranjankagri.testingagent.observe.RunReport;
import com.niranjankagri.testingagent.reasoning.ModelClient;
import com.niranjankagri.testingagent.tools.LocalToolChannel;
import com.niranjankagri.testingagent.tools.TicketDeskTools;
import com.niranjankagri.testingagent.tools.ToolChannel;
import com.niranjankagri.testingagent.tools.ToolGateway;

import java.nio.file.Path;
import java.time.Clock;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * One complete run, wired: a fresh Ticket Desk (its own database), the tools behind MCP (or in-process),
 * the model, the loop, the report. Every run starts from the same seeded data, so runs never affect each
 * other and a replay sees what the recording saw.
 */
public final class AgentRunner {

    /**
     * Which app the agent tests: every seeded defect on, or none. NEW_A and NEW_B hold the second set of defects,
     * NEW_C and NEW_D the third, NEW_E and NEW_F the fourth, NEW_G and NEW_H the fifth, NEW_I and NEW_J the sixth, NEW_K and NEW_L the seventh ({@link Defect}), each split so that each
     * build also has requirements that hold: a false finding shows there.
     */
    public enum Build {
        DEFECTS, HARDENED, NEW_A, NEW_B, NEW_C, NEW_D, NEW_E, NEW_F, NEW_G, NEW_H, NEW_I, NEW_J, NEW_K, NEW_L;

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }

        Set<Defect> defects() {
            return switch (this) {
                case DEFECTS -> Defect.seeded();
                case HARDENED -> EnumSet.noneOf(Defect.class);
                case NEW_A -> EnumSet.of(Defect.NO_GROUP_LIMIT, Defect.EVENT_PAGE_ADDS_FEE, Defect.MY_BOOKINGS_LISTS_ALL);
                case NEW_B -> EnumSet.of(Defect.CANCEL_RETURNS_ONE_SEAT, Defect.PAGE_OVER_LIMIT);
                case NEW_C -> EnumSet.of(Defect.OVERBOOK_BY_ONE, Defect.ONE_PAGE_WRONG_PRICE, Defect.ONE_BOOKING_VISIBLE);
                case NEW_D -> EnumSet.of(Defect.CANCEL_RETURNS_EXTRA_SEAT, Defect.OTHER_PAGE_OVER_LIMIT);
                case NEW_E -> EnumSet.of(Defect.GROUP_LIMIT_ONE_TOO_HIGH, Defect.LIST_WRONG_PRICE, Defect.MY_BOOKINGS_ADDS_ONE);
                case NEW_F -> EnumSet.of(Defect.CANCEL_LOSES_ONE_SEAT, Defect.FIRST_PAGE_OVER_LIMIT);
                case NEW_G -> EnumSet.of(Defect.SOLD_OUT_TAKES_ONE, Defect.API_WRONG_PRICE, Defect.LAST_BOOKING_VISIBLE);
                case NEW_H -> EnumSet.of(Defect.CANCEL_RETURNS_DOUBLE, Defect.ALL_PAGES_OVER_LIMIT);
                case NEW_I -> EnumSet.of(Defect.OVERBOOKING_COUNT_STOPS_AT_ZERO, Defect.ONE_PAGE_OLD_PRICE,
                        Defect.REFUSAL_SHOWS_BOOKING);
                case NEW_J -> EnumSet.of(Defect.CANCEL_RETURNS_TO_OTHER_EVENT, Defect.TWO_PAGES_OVER_LIMIT);
                case NEW_K -> EnumSet.of(Defect.DOUBLE_THE_SEATS_LEFT_ACCEPTED, Defect.LIST_SWAPS_TWO_PRICES,
                        Defect.EMPTY_LIST_SHOWS_ALL);
                case NEW_L -> EnumSet.of(Defect.CANCEL_RETURNS_HALF, Defect.SLOW_PAGE_JUST_OVER_LIMIT);
            };
        }
    }

    /** How the agent reaches the tools. MCP is the real setup; LOCAL skips the child process. */
    public enum Channel { MCP, LOCAL }

    private final KnowledgeBase knowledge;
    private final Path outputRoot;

    /**
     * @param knowledge  approved knowledge
     * @param outputRoot runs go to {@code <outputRoot>/<build>/<goal>/}
     */
    public AgentRunner(KnowledgeBase knowledge, Path outputRoot) {
        this.knowledge = knowledge;
        this.outputRoot = outputRoot;
    }

    /** Runs one goal against one build and writes its trace and report. */
    public RunResult run(Goal goal, Build build, ModelClient model, Channel channel) {
        Path runDir = outputRoot.resolve(build.key()).resolve(goal.id()).toAbsolutePath();
        try (TicketDeskApp app = TicketDeskApp.start(0, runDir.resolve("ticketdesk.db"), build.defects());
             ToolChannel tools = channel(goal, app, runDir, channel)) {
            RunResult result = new AgentLoop(goal, knowledge, tools, model)
                    .run(build.key() + "/" + goal.id(), build.key(), runDir);
            RunReport.write(result, runDir.resolve("report.md"));
            return result;
        }
    }

    private static ToolChannel channel(Goal goal, TicketDeskApp app, Path runDir, Channel channel) {
        Set<String> allowed = new HashSet<>(goal.allowedTools());
        if (channel == Channel.MCP) {
            return new McpToolChannel(app.baseUrl(), app.databaseFile(), runDir, allowed, goal.budget().maxWrites());
        }
        return new LocalToolChannel(new ToolGateway(
                new TicketDeskTools(app.baseUrl(), app.databaseFile(), runDir),
                new ToolPermissions(allowed, goal.budget().maxWrites()),
                new ApprovalGate(runDir.resolve("approvals"), Clock.systemUTC())));
    }
}
