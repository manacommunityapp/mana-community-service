package com.manacommunity.platform.websocket;

import lombok.extern.slf4j.Slf4j;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import java.time.Duration;

/**
 * Keeps trying to reach Redis while the server starts. The plain container gives up after one Redis
 * timeout, and that stops the whole server from booting on a busy host. Waiting here leaves the
 * timeout for ordinary requests as short as it is.
 */
@Slf4j
public class PatientRedisListenerContainer extends RedisMessageListenerContainer {

    private final Duration patience;
    private final Duration pause;

    public PatientRedisListenerContainer(Duration patience, Duration pause) {
        this.patience = patience;
        this.pause = pause;
    }

    @Override
    public void start() {
        long giveUpAt = System.nanoTime() + patience.toNanos();
        while (true) {
            try {
                super.start();
                return;
            } catch (RuntimeException failure) {
                if (!isUnreachable(failure) || System.nanoTime() >= giveUpAt) {
                    throw failure;
                }
                log.warn("Redis did not answer while starting, trying again: {}",
                        NestedExceptionUtils.getMostSpecificCause(failure).getMessage());
                // The failed attempt leaves the container marked as started, and then start() does nothing.
                super.stop();
                pause(failure);
            }
        }
    }

    private void pause(RuntimeException failure) {
        try {
            Thread.sleep(pause.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw failure;
        }
    }

    private static boolean isUnreachable(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof RedisConnectionFailureException) {
                return true;
            }
        }
        return false;
    }
}
