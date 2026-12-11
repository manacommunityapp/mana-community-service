package com.manacommunity.api.unit.sports;

import com.manacommunity.api.sports.model.SportsAuctionPlayer.PlayerStatus;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The database check on sports_auction_player.status is replaced by a migration. If a status is
 * added to the enum and not to the newest version of that check, saving it fails in production
 * (as WITHDRAWN did), because tests build their schema from the entities and would not notice.
 */
class AuctionPlayerStatusConstraintMigrationTest {

    private static final Path MIGRATIONS = Path.of("src/main/resources/db/migration");

    @Test
    void theNewestStatusCheckAllowsEveryPlayerStatus() throws IOException {
        Path newest;
        try (Stream<Path> files = Files.list(MIGRATIONS)) {
            newest = files
                    .filter(p -> p.getFileName().toString().endsWith(".sql"))
                    .filter(p -> read(p).contains("sports_auction_player_status_check")
                            && read(p).contains("ADD CONSTRAINT"))
                    .max(Comparator.comparingInt(AuctionPlayerStatusConstraintMigrationTest::version))
                    .orElseThrow(() -> new AssertionError("No migration defines sports_auction_player_status_check"));
        }

        String sql = read(newest);
        for (PlayerStatus status : PlayerStatus.values()) {
            assertThat(sql).as("%s must allow %s", newest.getFileName(), status).contains("'" + status.name() + "'");
        }
    }

    private static int version(Path migration) {
        String name = migration.getFileName().toString();
        return Integer.parseInt(name.substring(1, name.indexOf("__")));
    }

    private static String read(Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
