package com.manacommunity.api.sports;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.manacommunity.api.sports.model.SportsTournament;
import com.manacommunity.api.sports.model.SportsTournamentAnnouncement;
import com.manacommunity.api.sports.model.SportsTournamentGalleryImage;
import com.manacommunity.api.sports.model.SportsTournamentTimelineEntry;
import org.hibernate.LazyInitializationException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The tournament behind these records is not loaded any more when the answer is written. */
class SportsTournamentContentJsonTest {

    private final ObjectMapper json = new ObjectMapper().registerModule(new JavaTimeModule());

    /** Stands in for the unloaded record: reading anything from it fails, as it does in the server. */
    private static final class NotLoaded extends SportsTournament {
        @Override
        public String getName() {
            throw new LazyInitializationException("no session");
        }
    }

    @Test
    void announcementIsWrittenWithoutItsTournament() {
        JsonNode node = json.valueToTree(SportsTournamentAnnouncement.builder()
                .id(1L).tournament(new NotLoaded()).content("Registration opens").build());

        assertThat(node.get("content").asText()).isEqualTo("Registration opens");
        assertThat(node.has("tournament")).isFalse();
    }

    @Test
    void galleryImageIsWrittenWithoutItsTournament() {
        JsonNode node = json.valueToTree(SportsTournamentGalleryImage.builder()
                .id(2L).tournament(new NotLoaded()).imageUrl("https://example.test/a.jpg").build());

        assertThat(node.get("imageUrl").asText()).isEqualTo("https://example.test/a.jpg");
        assertThat(node.has("tournament")).isFalse();
    }

    @Test
    void timelineEntryIsWrittenWithoutItsTournament() {
        JsonNode node = json.valueToTree(SportsTournamentTimelineEntry.builder()
                .id(3L).tournament(new NotLoaded()).title("Finals").build());

        assertThat(node.get("title").asText()).isEqualTo("Finals");
        assertThat(node.has("tournament")).isFalse();
    }
}
