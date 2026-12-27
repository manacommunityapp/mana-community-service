package com.manacommunity.api.controller;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.*;

/**
 * Exposes live database metadata (tables, columns, PK/FK relationships, unique constraints,
 * indexes, estimated row counts, sizes, and Liquibase migration history) for the Super Admin
 * Platform Control Center ER Explorer.
 *
 * <p>Strictly SUPER_ADMIN-only and metadata-read-only — never exposes raw table rows or
 * arbitrary SQL execution.</p>
 */
@Slf4j
@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('SUPER_ADMIN')")
@RequiredArgsConstructor
public class DbSchemaController {

    private final JdbcTemplate jdbcTemplate;

    @Value("${spring.jpa.properties.hibernate.default_schema:manacommunity}")
    private String dbSchema;

    /** Backward-compatible summary record. */
    public record TableSchema(String name, List<String> columns) {}

    public record ColumnMetadata(
            String name,
            String dataType,
            boolean nullable,
            String defaultValue,
            boolean primaryKey,
            boolean unique,
            String foreignKeyTarget
    ) {}

    public record RelationshipEdge(
            String constraintName,
            String sourceTable,
            String sourceColumn,
            String targetTable,
            String targetColumn
    ) {}

    public record DetailedTableSchema(
            String name,
            String module,
            Long estimatedRowCount,
            Long totalSizeBytes,
            List<ColumnMetadata> columns,
            List<String> indexes
    ) {}

    public record DetailedDbSchemaResponse(
            String schemaName,
            Instant capturedAt,
            int tableCount,
            int relationshipCount,
            List<DetailedTableSchema> tables,
            List<RelationshipEdge> relationships,
            List<String> warnings
    ) {}

    public record MigrationEntry(
            String id,
            String author,
            String filename,
            String executedAt,
            String execType,
            String description
    ) {}

    public record MigrationHistoryResponse(
            boolean available,
            String message,
            int totalExecuted,
            List<MigrationEntry> recentMigrations
    ) {}

    public record ConnectionStateCount(String state, long count) {}

    public record SlowQueryEntry(
            long calls,
            double meanExecTimeMs,
            double totalExecTimeMs,
            long rows,
            String queryPreview
    ) {}

    public record LockEntry(
            long pid,
            String lockType,
            String mode,
            boolean granted,
            String relation,
            String state
    ) {}

    public record IndexUsageEntry(
            String tableName,
            String indexName,
            long scans,
            long tuplesRead,
            long sizeBytes
    ) {}

    public record DatabasePerformanceResponse(
            Instant capturedAt,
            List<ConnectionStateCount> connectionStates,
            boolean slowQueriesAvailable,
            String slowQueriesNote,
            List<SlowQueryEntry> slowQueries,
            List<LockEntry> activeLocks,
            List<IndexUsageEntry> indexUsage,
            List<String> warnings
    ) {}

    /**
     * GET /api/admin/db-schema
     * Returns every table in the application schema with its columns (in ordinal order).
     */
    @GetMapping("/db-schema")
    public ResponseEntity<List<TableSchema>> getDbSchema() {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            """
            SELECT table_name, column_name
            FROM information_schema.columns
            WHERE table_schema = ?
              AND table_name NOT IN ('flyway_schema_history', 'databasechangelog', 'databasechangeloglock')
            ORDER BY table_name, ordinal_position
            """,
            dbSchema
        );

        Map<String, List<String>> byTable = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            String table = (String) row.get("table_name");
            String column = (String) row.get("column_name");
            byTable.computeIfAbsent(table, k -> new ArrayList<>()).add(column);
        }

        List<TableSchema> result = new ArrayList<>();
        byTable.forEach((name, columns) -> result.add(new TableSchema(name, columns)));
        return ResponseEntity.ok(result);
    }

    /**
     * GET /api/admin/db-schema/detailed
     * Returns full ER metadata including PKs, FKs, types, nullability, unique constraints,
     * indexes, estimated row counts, sizes, and inferred module ownership.
     */
    @GetMapping("/db-schema/detailed")
    public ResponseEntity<DetailedDbSchemaResponse> getDetailedDbSchema() {
        List<String> warnings = new ArrayList<>();

        Map<String, Set<String>> pkColumns = loadConstraintColumns("PRIMARY KEY", warnings);
        Map<String, Set<String>> uniqueColumns = loadConstraintColumns("UNIQUE", warnings);
        List<RelationshipEdge> relationships = loadForeignKeys(warnings);
        Map<String, String> fkByTableCol = new HashMap<>();
        for (RelationshipEdge edge : relationships) {
            fkByTableCol.put(edge.sourceTable() + "." + edge.sourceColumn(),
                    edge.targetTable() + "." + edge.targetColumn());
        }
        Map<String, List<String>> indexesByTable = loadIndexes(warnings);
        Map<String, Long[]> statsByTable = loadTableStats(warnings);

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            """
            SELECT table_name, column_name, data_type, is_nullable, column_default
            FROM information_schema.columns
            WHERE table_schema = ?
              AND table_name NOT IN ('flyway_schema_history', 'databasechangelog', 'databasechangeloglock')
            ORDER BY table_name, ordinal_position
            """,
            dbSchema
        );

        Map<String, List<ColumnMetadata>> colsByTable = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            String table = (String) row.get("table_name");
            String column = (String) row.get("column_name");
            String dataType = (String) row.get("data_type");
            boolean nullable = "YES".equalsIgnoreCase(String.valueOf(row.get("is_nullable")));
            String defaultValue = row.get("column_default") != null ? String.valueOf(row.get("column_default")) : null;
            boolean isPk = pkColumns.getOrDefault(table, Set.of()).contains(column);
            boolean isUnique = uniqueColumns.getOrDefault(table, Set.of()).contains(column);
            String fkTarget = fkByTableCol.get(table + "." + column);

            colsByTable.computeIfAbsent(table, k -> new ArrayList<>())
                    .add(new ColumnMetadata(column, dataType, nullable, defaultValue, isPk, isUnique, fkTarget));
        }

        List<DetailedTableSchema> tables = new ArrayList<>();
        colsByTable.forEach((table, columns) -> {
            Long[] stats = statsByTable.get(table);
            Long estRows = stats != null ? stats[0] : null;
            Long totalBytes = stats != null ? stats[1] : null;
            tables.add(new DetailedTableSchema(
                    table,
                    inferModule(table),
                    estRows,
                    totalBytes,
                    columns,
                    indexesByTable.getOrDefault(table, List.of())
            ));
        });

        return ResponseEntity.ok(new DetailedDbSchemaResponse(
                dbSchema,
                Instant.now(),
                tables.size(),
                relationships.size(),
                tables,
                relationships,
                warnings
        ));
    }

    /**
     * GET /api/admin/db-schema/migrations
     * Returns recent Liquibase changeset execution history without modifying state.
     */
    @GetMapping("/db-schema/migrations")
    public ResponseEntity<MigrationHistoryResponse> getMigrationHistory() {
        try {
            Integer total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM databasechangelog", Integer.class);
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                """
                SELECT id, author, filename, dateexecuted, exectype, description
                FROM databasechangelog
                ORDER BY dateexecuted DESC NULLS LAST, orderexecuted DESC NULLS LAST
                LIMIT 50
                """
            );
            List<MigrationEntry> entries = new ArrayList<>();
            for (Map<String, Object> r : rows) {
                entries.add(new MigrationEntry(
                        String.valueOf(r.get("id")),
                        String.valueOf(r.get("author")),
                        String.valueOf(r.get("filename")),
                        r.get("dateexecuted") != null ? String.valueOf(r.get("dateexecuted")) : null,
                        r.get("exectype") != null ? String.valueOf(r.get("exectype")) : null,
                        r.get("description") != null ? String.valueOf(r.get("description")) : null
                ));
            }
            return ResponseEntity.ok(new MigrationHistoryResponse(
                    true,
                    "Loaded from databasechangelog",
                    total != null ? total : entries.size(),
                    entries
            ));
        } catch (Exception e) {
            log.debug("Liquibase migration history unavailable: {}", e.getMessage());
            return ResponseEntity.ok(new MigrationHistoryResponse(
                    false,
                    "databasechangelog table is unavailable or inaccessible.",
                    0,
                    List.of()
            ));
        }
    }

    /**
     * GET /api/admin/db-schema/performance
     * Returns read-only PostgreSQL connection states, slow queries (when pg_stat_statements
     * is installed), active locks, and index usage stats. Never returns raw user table rows.
     */
    @GetMapping("/db-schema/performance")
    public ResponseEntity<DatabasePerformanceResponse> getDatabasePerformance() {
        List<String> warnings = new ArrayList<>();

        List<ConnectionStateCount> connStates = new ArrayList<>();
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                """
                SELECT COALESCE(state, 'unknown') AS state, COUNT(*) AS cnt
                FROM pg_stat_activity
                WHERE datname = current_database()
                GROUP BY state
                ORDER BY cnt DESC
                """
            );
            for (Map<String, Object> r : rows) {
                connStates.add(new ConnectionStateCount(
                        String.valueOf(r.get("state")),
                        r.get("cnt") instanceof Number n ? n.longValue() : 0L
                ));
            }
        } catch (Exception e) {
            warnings.add("pg_stat_activity unavailable: " + e.getMessage());
        }

        boolean slowAvailable = false;
        String slowNote = "pg_stat_statements extension not enabled or inaccessible.";
        List<SlowQueryEntry> slowQueries = new ArrayList<>();
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                """
                SELECT calls,
                       ROUND(mean_exec_time::numeric, 2) AS mean_ms,
                       ROUND(total_exec_time::numeric, 2) AS total_ms,
                       rows,
                       LEFT(REGEXP_REPLACE(query, '\\s+', ' ', 'g'), 140) AS query_preview
                FROM pg_stat_statements
                ORDER BY mean_exec_time DESC
                LIMIT 15
                """
            );
            slowAvailable = true;
            slowNote = "Loaded from pg_stat_statements (truncated, normalized query text only).";
            for (Map<String, Object> r : rows) {
                slowQueries.add(new SlowQueryEntry(
                        r.get("calls") instanceof Number n ? n.longValue() : 0L,
                        r.get("mean_ms") instanceof Number n ? n.doubleValue() : 0.0,
                        r.get("total_ms") instanceof Number n ? n.doubleValue() : 0.0,
                        r.get("rows") instanceof Number n ? n.longValue() : 0L,
                        String.valueOf(r.get("query_preview"))
                ));
            }
        } catch (Exception e) {
            log.debug("pg_stat_statements unavailable: {}", e.getMessage());
        }

        List<LockEntry> activeLocks = new ArrayList<>();
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                """
                SELECT l.pid,
                       l.locktype,
                       l.mode,
                       l.granted,
                       COALESCE(c.relname, '-') AS relation,
                       COALESCE(a.state, 'unknown') AS state
                FROM pg_locks l
                LEFT JOIN pg_class c ON c.oid = l.relation
                LEFT JOIN pg_stat_activity a ON a.pid = l.pid
                WHERE l.locktype IN ('relation', 'transactionid', 'tuple')
                ORDER BY l.granted ASC, l.pid ASC
                LIMIT 30
                """
            );
            for (Map<String, Object> r : rows) {
                activeLocks.add(new LockEntry(
                        r.get("pid") instanceof Number n ? n.longValue() : 0L,
                        String.valueOf(r.get("locktype")),
                        String.valueOf(r.get("mode")),
                        Boolean.TRUE.equals(r.get("granted")),
                        String.valueOf(r.get("relation")),
                        String.valueOf(r.get("state"))
                ));
            }
        } catch (Exception e) {
            warnings.add("pg_locks unavailable: " + e.getMessage());
        }

        List<IndexUsageEntry> indexUsage = new ArrayList<>();
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                """
                SELECT relname AS table_name,
                       indexrelname AS index_name,
                       idx_scan,
                       idx_tup_read,
                       pg_relation_size(indexrelid) AS size_bytes
                FROM pg_stat_user_indexes
                WHERE schemaname = ?
                ORDER BY idx_scan ASC, pg_relation_size(indexrelid) DESC
                LIMIT 30
                """,
                dbSchema
            );
            for (Map<String, Object> r : rows) {
                indexUsage.add(new IndexUsageEntry(
                        String.valueOf(r.get("table_name")),
                        String.valueOf(r.get("index_name")),
                        r.get("idx_scan") instanceof Number n ? n.longValue() : 0L,
                        r.get("idx_tup_read") instanceof Number n ? n.longValue() : 0L,
                        r.get("size_bytes") instanceof Number n ? n.longValue() : 0L
                ));
            }
        } catch (Exception e) {
            warnings.add("pg_stat_user_indexes unavailable: " + e.getMessage());
        }

        return ResponseEntity.ok(new DatabasePerformanceResponse(
                Instant.now(),
                connStates,
                slowAvailable,
                slowNote,
                slowQueries,
                activeLocks,
                indexUsage,
                warnings
        ));
    }

    private Map<String, Set<String>> loadConstraintColumns(String constraintType, List<String> warnings) {
        Map<String, Set<String>> result = new HashMap<>();
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                """
                SELECT tc.table_name, kcu.column_name
                FROM information_schema.table_constraints tc
                JOIN information_schema.key_column_usage kcu
                  ON tc.constraint_name = kcu.constraint_name
                 AND tc.table_schema = kcu.table_schema
                 AND tc.table_name = kcu.table_name
                WHERE tc.table_schema = ? AND tc.constraint_type = ?
                """,
                dbSchema, constraintType
            );
            for (Map<String, Object> r : rows) {
                result.computeIfAbsent((String) r.get("table_name"), k -> new HashSet<>())
                        .add((String) r.get("column_name"));
            }
        } catch (Exception e) {
            warnings.add("Could not load " + constraintType + " metadata: " + e.getMessage());
        }
        return result;
    }

    private List<RelationshipEdge> loadForeignKeys(List<String> warnings) {
        List<RelationshipEdge> edges = new ArrayList<>();
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                """
                SELECT tc.constraint_name,
                       kcu.table_name AS source_table,
                       kcu.column_name AS source_column,
                       ccu.table_name AS target_table,
                       ccu.column_name AS target_column
                FROM information_schema.table_constraints tc
                JOIN information_schema.key_column_usage kcu
                  ON tc.constraint_name = kcu.constraint_name
                 AND tc.table_schema = kcu.table_schema
                JOIN information_schema.constraint_column_usage ccu
                  ON ccu.constraint_name = tc.constraint_name
                 AND ccu.table_schema = tc.table_schema
                WHERE tc.table_schema = ? AND tc.constraint_type = 'FOREIGN KEY'
                ORDER BY kcu.table_name, kcu.column_name
                """,
                dbSchema
            );
            for (Map<String, Object> r : rows) {
                edges.add(new RelationshipEdge(
                        (String) r.get("constraint_name"),
                        (String) r.get("source_table"),
                        (String) r.get("source_column"),
                        (String) r.get("target_table"),
                        (String) r.get("target_column")
                ));
            }
        } catch (Exception e) {
            warnings.add("Could not load foreign key metadata: " + e.getMessage());
        }
        return edges;
    }

    private Map<String, List<String>> loadIndexes(List<String> warnings) {
        Map<String, List<String>> map = new HashMap<>();
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT tablename, indexname FROM pg_indexes WHERE schemaname = ? ORDER BY tablename, indexname",
                dbSchema
            );
            for (Map<String, Object> r : rows) {
                map.computeIfAbsent((String) r.get("tablename"), k -> new ArrayList<>())
                        .add((String) r.get("indexname"));
            }
        } catch (Exception e) {
            warnings.add("Could not load index metadata: " + e.getMessage());
        }
        return map;
    }

    private Map<String, Long[]> loadTableStats(List<String> warnings) {
        Map<String, Long[]> map = new HashMap<>();
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                """
                SELECT relname AS table_name,
                       GREATEST(reltuples::bigint, 0) AS est_rows,
                       pg_total_relation_size(c.oid) AS total_bytes
                FROM pg_class c
                JOIN pg_namespace n ON n.oid = c.relnamespace
                WHERE n.nspname = ? AND c.relkind = 'r'
                """,
                dbSchema
            );
            for (Map<String, Object> r : rows) {
                Number est = (Number) r.get("est_rows");
                Number bytes = (Number) r.get("total_bytes");
                map.put((String) r.get("table_name"), new Long[]{
                        est != null ? est.longValue() : null,
                        bytes != null ? bytes.longValue() : null
                });
            }
        } catch (Exception e) {
            warnings.add("Could not load table size/row estimates: " + e.getMessage());
        }
        return map;
    }

    static String inferModule(String tableName) {
        if (tableName == null) return "Core";
        String t = tableName.toLowerCase(Locale.ROOT);
        if (t.startsWith("sports_") || t.startsWith("tournament") || t.startsWith("auction_") || t.startsWith("match_")) return "Sports";
        if (t.startsWith("event_") || t.startsWith("pooja_")) return "Events";
        if (t.startsWith("finance_") || t.startsWith("cfbos_") || t.startsWith("invoice") || t.startsWith("ledger") || t.startsWith("payment") || t.startsWith("wallet")) return "Finance & Payments";
        if (t.startsWith("fresh_") || t.startsWith("food_") || t.startsWith("wellness_basket")) return "Mana Fresh & Food";
        if (t.startsWith("hr_") || t.startsWith("hrm_") || t.startsWith("employee") || t.startsWith("staff_") || t.startsWith("mw_")) return "Workforce & HRM";
        if (t.startsWith("market") || t.startsWith("group_buy") || t.startsWith("offer") || t.startsWith("coupon")) return "Marketplace & Commerce";
        if (t.startsWith("vendor") || t.startsWith("vms_") || t.startsWith("procurement") || t.startsWith("rfq")) return "Vendor & Procurement";
        if (t.startsWith("edu") || t.startsWith("school") || t.startsWith("academy")) return "Education & Academy";
        if (t.startsWith("health") || t.startsWith("wellness") || t.startsWith("clinical") || t.startsWith("insurance")) return "Healthcare & Insurance";
        if (t.startsWith("cpos_") || t.startsWith("crm_") || t.startsWith("property") || t.startsWith("lease")) return "Property & CRM";
        if (t.startsWith("visitor") || t.startsWith("gate_") || t.startsWith("anpr") || t.startsWith("parking") || t.startsWith("emergency") || t.startsWith("sos_") || t.startsWith("security")) return "Security & Mobility";
        if (t.startsWith("helpdesk") || t.startsWith("ticket") || t.startsWith("asset") || t.startsWith("iot_") || t.startsWith("meter")) return "Facilities & IoT";
        if (t.startsWith("chat_") || t.startsWith("comm_") || t.startsWith("social_") || t.startsWith("kitty_") || t.startsWith("post") || t.startsWith("poll")) return "Social & Chat";
        if (t.startsWith("notif") || t.startsWith("email_") || t.startsWith("sms_") || t.startsWith("outbox")) return "Notifications & Messaging";
        if (t.startsWith("platform_") || t.startsWith("audit_") || t.startsWith("data_rights") || t.startsWith("data_deletion")) return "Platform & Audit";
        if (t.startsWith("cpn_")) return "Professional Network";
        if (t.startsWith("community") || t.startsWith("app_user") || t.startsWith("role") || t.startsWith("permission") || t.startsWith("org")) return "Identity & Community";
        return "Core";
    }
}
