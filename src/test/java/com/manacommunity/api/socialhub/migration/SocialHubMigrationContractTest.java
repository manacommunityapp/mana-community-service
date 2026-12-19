package com.manacommunity.api.socialhub.migration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Static contract guard for the additive V708/U708 Social Hub migration pair.
 *
 * <p>Local PostgreSQL/psql/Docker is not available in every build environment,
 * so this test locks down the safety invariants that must hold before the SQL
 * is executed by Flyway on a real PostgreSQL staging snapshot.</p>
 */
@DisplayName("Social Hub Migration Contract Test Suite")
class SocialHubMigrationContractTest {

    private static final Path MIGRATION = Paths.get(
            "src/main/resources/db/migration/V708__social_hub_foundation.sql");
    private static final Path ROLLBACK = Paths.get(
            "src/main/resources/db/rollback/U708__social_hub_foundation.sql");

    private static final Set<String> NEW_TABLES = Set.of(
            "social_circle",
            "social_circle_capability",
            "social_circle_member",
            "social_circle_invitation",
            "social_circle_join_request",
            "social_circle_legacy_map"
    );

    @Test
    @DisplayName("V708 only creates the additive unified hub tables")
    void migrationCreatesAdditiveTablesOnly() throws IOException {
        String sql = read(MIGRATION);

        Set<String> created = matches(sql,
                "(?i)CREATE\\s+TABLE\\s+IF\\s+NOT\\s+EXISTS\\s+manacommunity\\.(\\w+)");
        assertEquals(NEW_TABLES, created);

        Set<String> dropped = matches(sql,
                "(?i)DROP\\s+TABLE\\s+(?:IF\\s+EXISTS\\s+)?([\\w.]+)");
        assertEquals(Set.of("_social_hub_sg_map"), dropped,
                "V708 may only drop its temporary mapping table, never legacy tables");

        String upper = sql.toUpperCase(Locale.ROOT);
        assertFalse(upper.contains("DELETE FROM"), "V708 must not delete legacy rows");
        assertFalse(upper.contains("TRUNCATE "), "V708 must not truncate legacy rows");
        assertFalse(upper.contains("ALTER TABLE MANACOMMUNITY."), "V708 must not alter legacy tables");
        assertFalse(upper.contains("DROP TABLE IF EXISTS MANACOMMUNITY."),
                "V708 must not drop schema-qualified legacy tables");
        assertFalse(upper.contains("DROP DATABASE"), "V708 must not drop a database");
    }

    @Test
    @DisplayName("V708 preserves kitty IDs, maps social group IDs, and hashes invitations")
    void migrationPreservesIdentityAndHardensInvitations() throws IOException {
        String sql = read(MIGRATION);

        assertTrue(sql.contains("pg_get_serial_sequence('manacommunity.social_circle', 'id')"));
        assertTrue(sql.contains("setval("), "Sequence must advance past preserved kitty circle IDs");
        assertTrue(sql.contains("ON CONFLICT (id) DO NOTHING"));
        assertTrue(sql.contains("'KITTY_CIRCLE'"));
        assertTrue(sql.contains("'SOCIAL_GROUP'"));
        assertTrue(sql.contains("social_circle_legacy_map"));
        assertTrue(sql.contains("source_system, source_id, circle_id"));

        assertTrue(sql.contains("'expired-legacy-invite-'"),
                "Legacy raw-token invitations must be expired during backfill");
        assertTrue(sql.contains("LOWER(ki.invite_token_hash)"),
                "Only 64-hex hashed invitation tokens may be copied");
        assertTrue(sql.contains("REFERENCES manacommunity.community(id)"));
        assertTrue(sql.contains("REFERENCES manacommunity.app_user(id)"));
    }

    @Test
    @DisplayName("U708 rollback only drops additive hub tables in reverse dependency order")
    void rollbackOnlyDropsNewTablesInDependencyOrder() throws IOException {
        String sql = read(ROLLBACK);

        List<String> drops = matchesOrdered(sql,
                "(?i)DROP\\s+TABLE\\s+IF\\s+EXISTS\\s+manacommunity\\.(\\w+)");

        Set<String> unique = new LinkedHashSet<>(drops);
        assertEquals(NEW_TABLES, unique);
        assertEquals(NEW_TABLES.size(), drops.size(), "Each additive table should be dropped once");
        assertEquals("social_circle", drops.get(drops.size() - 1),
                "Base social_circle table must be dropped after dependent tables");

        String upper = sql.toUpperCase(Locale.ROOT);
        assertFalse(upper.contains("KITTY_"), "Rollback must never touch kitty legacy tables");
        assertFalse(upper.contains("SOCIAL_GROUPS"), "Rollback must never touch legacy social tables");
        assertFalse(upper.contains("DELETE FROM"));
        assertFalse(upper.contains("ALTER TABLE"));
    }

    private static String read(Path path) throws IOException {
        assertTrue(Files.exists(path), "Missing migration file: " + path);
        return Files.readString(path);
    }

    private static Set<String> matches(String content, String regex) {
        return new LinkedHashSet<>(matchesOrdered(content, regex));
    }

    private static List<String> matchesOrdered(String content, String regex) {
        Matcher matcher = Pattern.compile(regex).matcher(content);
        java.util.ArrayList<String> values = new java.util.ArrayList<>();
        while (matcher.find()) {
            values.add(matcher.group(1).toLowerCase(Locale.ROOT));
        }
        return values.stream().collect(Collectors.toList());
    }
}
