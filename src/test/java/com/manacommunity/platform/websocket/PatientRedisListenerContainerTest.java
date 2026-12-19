package com.manacommunity.platform.websocket;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PatientRedisListenerContainerTest {

    private final RedisConnectionFactory redis = mock(RedisConnectionFactory.class);

    private PatientRedisListenerContainer container() {
        PatientRedisListenerContainer container =
                new PatientRedisListenerContainer(Duration.ofMillis(300), Duration.ofMillis(20));
        container.setConnectionFactory(redis);
        container.addMessageListener((message, pattern) -> { }, new ChannelTopic("test"));
        container.afterPropertiesSet();
        return container;
    }

    @Test
    void triesAgainAndGivesUpInTheEnd() {
        when(redis.getConnection()).thenThrow(new RedisConnectionFailureException("Unable to connect to Redis"));

        assertThatThrownBy(container()::start).hasStackTraceContaining("Unable to connect to Redis");

        verify(redis, atLeast(2)).getConnection();
    }

    @Test
    void doesNotRepeatOtherFailures() {
        when(redis.getConnection()).thenThrow(new IllegalStateException("wrong settings"));

        assertThatThrownBy(container()::start).hasStackTraceContaining("wrong settings");

        verify(redis, times(1)).getConnection();
    }
}
