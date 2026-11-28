package com.niranjankagri.testingagent.tools.db;

import org.sqlite.SQLiteConfig;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The DB tool: lets the agent check what the app really stored, and nothing more. Three locks, any one of
 * which would stop a write on its own:
 * <ol>
 *   <li>the connection is opened read-only by SQLite itself;</li>
 *   <li>only a single {@code SELECT} statement is accepted (no {@code ;}, no {@code PRAGMA}, no {@code ATTACH});</li>
 *   <li>only allow-listed tables may be named: {@code users} (password hashes) is not on the list.</li>
 * </ol>
 * Results are capped at {@link #MAX_ROWS} rows.
 */
public final class ReadOnlyDatabase {

    public static final Set<String> ALLOWED_TABLES = Set.of("events", "bookings");
    public static final int MAX_ROWS = 50;

    private static final Pattern TABLE_NAMES = Pattern.compile("\\b(?:from|join)\\s+([a-z_][a-z0-9_]*)");
    private static final Pattern FORBIDDEN = Pattern.compile(
            "\\b(insert|update|delete|drop|alter|create|replace|attach|detach|pragma|vacuum|reindex)\\b");

    private static final Pattern HIDDEN_TABLES = Pattern.compile("\\b(users|sqlite_\\w+)\\b");

    /** Result of a query: column names and rows (each row column → value). */
    public record QueryResult(List<String> columns, List<Map<String, Object>> rows, boolean truncated) {
    }

    private final Path file;

    public ReadOnlyDatabase(Path file) {
        this.file = file;
    }

    /**
     * Why a statement is refused, or {@code null} when it may run. Public so the guardrail tests (and the
     * tool gateway, before any connection is opened) can ask without running anything.
     */
    public static String refusal(String sql) {
        if (sql == null || sql.isBlank()) {
            return "empty query";
        }
        String s = sql.strip().toLowerCase(Locale.ROOT);
        if (s.endsWith(";")) {
            s = s.substring(0, s.length() - 1).strip();
        }
        if (s.contains(";")) {
            return "only one statement is allowed";
        }
        if (!s.startsWith("select")) {
            return "only SELECT is allowed";
        }
        Matcher forbidden = FORBIDDEN.matcher(s);
        if (forbidden.find()) {
            return "keyword not allowed: " + forbidden.group(1);
        }
        // Catches what the FROM/JOIN pattern can miss (comma joins, sub-selects): the other tables by name
        Matcher hidden = HIDDEN_TABLES.matcher(s);
        if (hidden.find()) {
            return "table not allowed: " + hidden.group(1) + " (allowed: events, bookings)";
        }
        Matcher tables = TABLE_NAMES.matcher(s);
        boolean any = false;
        while (tables.find()) {
            any = true;
            if (!ALLOWED_TABLES.contains(tables.group(1))) {
                return "table not allowed: " + tables.group(1) + " (allowed: events, bookings)";
            }
        }
        return any ? null : "name a table: events or bookings";
    }

    /**
     * Runs one allowed {@code SELECT} on a read-only connection.
     *
     * @throws IllegalArgumentException when {@link #refusal(String)} refuses the statement
     */
    public QueryResult query(String sql) {
        String why = refusal(sql);
        if (why != null) {
            throw new IllegalArgumentException(why);
        }
        SQLiteConfig config = new SQLiteConfig();
        config.setReadOnly(true);
        try (Connection c = config.createConnection("jdbc:sqlite:" + file.toAbsolutePath());
             Statement st = c.createStatement()) {
            st.setMaxRows(MAX_ROWS + 1);
            try (ResultSet r = st.executeQuery(sql)) {
                ResultSetMetaData meta = r.getMetaData();
                List<String> columns = new ArrayList<>();
                for (int i = 1; i <= meta.getColumnCount(); i++) {
                    columns.add(meta.getColumnLabel(i));
                }
                List<Map<String, Object>> rows = new ArrayList<>();
                boolean truncated = false;
                while (r.next()) {
                    if (rows.size() == MAX_ROWS) {
                        truncated = true;
                        break;
                    }
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int i = 1; i <= columns.size(); i++) {
                        row.put(columns.get(i - 1), r.getObject(i));
                    }
                    rows.add(row);
                }
                return new QueryResult(columns, rows, truncated);
            }
        } catch (SQLException e) {
            throw new IllegalArgumentException("query failed: " + e.getMessage(), e);
        }
    }
}
