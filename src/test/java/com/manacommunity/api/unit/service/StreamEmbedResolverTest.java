package com.manacommunity.api.unit.service;

import com.manacommunity.api.sports.model.StreamPlatform;
import com.manacommunity.api.sports.service.StreamEmbedResolver;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class StreamEmbedResolverTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            "https://m.youtube.com/watch?app=desktop&v=dQw4w9WgXcQ&t=10",
            "https://youtu.be/dQw4w9WgXcQ?si=abc",
            "https://youtube.com/live/dQw4w9WgXcQ",
            "  https://www.youtube.com/embed/dQw4w9WgXcQ "})
    void acceptsTheUsualYoutubeLinks(String url) {
        StreamEmbedResolver.Embed embed = StreamEmbedResolver.resolve(url).orElseThrow();
        assertThat(embed.platform()).isEqualTo(StreamPlatform.YOUTUBE);
        assertThat(embed.embedUrl()).startsWith("https://www.youtube.com/embed/dQw4w9WgXcQ?");
    }

    @Test
    void acceptsATwitchChannelAndLeavesTheFramingSiteToThePlayer() {
        StreamEmbedResolver.Embed embed = StreamEmbedResolver.resolve("https://www.twitch.tv/mana_sports").orElseThrow();
        assertThat(embed.platform()).isEqualTo(StreamPlatform.TWITCH);
        assertThat(embed.embedUrl()).isEqualTo("https://player.twitch.tv/?channel=mana_sports");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://www.youtube.com/watch?v=dQw4w9WgXcQ",
            "https://evil.example/?next=https://youtube.com/watch?v=dQw4w9WgXcQ",
            "https://youtube.com.evil.example/watch?v=dQw4w9WgXcQ",
            "https://youtube.com@evil.example/watch?v=dQw4w9WgXcQ",
            "https://www.youtube.com/@somechannel",
            "https://www.youtube.com/watch?v=short",
            "https://www.twitch.tv/videos/123456",
            "javascript:alert(1)",
            "not a link"})
    void refusesEverythingElse(String url) {
        assertThat(StreamEmbedResolver.resolve(url)).isEmpty();
    }
}
