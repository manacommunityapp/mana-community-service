package com.manacommunity.api.socialhub.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.atomic.LongAdder;

/**
 * Read-only telemetry for legacy compatibility dual-run comparisons.
 *
 * <p>Mismatches intentionally log only operation/community IDs and field names
 * (never member, invitation, payment, or financial values) and never alter a
 * legacy response.</p>
 */
@Slf4j
@Component
public class SocialHubDualRunTelemetry {

    private static final int MAX_LOGGED_DIFFERENCES = 20;

    private final LongAdder comparisons = new LongAdder();
    private final LongAdder matches = new LongAdder();
    private final LongAdder mismatches = new LongAdder();
    private final LongAdder errors = new LongAdder();

    public void recordMatch(String operation, Long communityId) {
        comparisons.increment();
        matches.increment();
        if (log.isDebugEnabled()) {
            log.debug("[social-hub-dual-run] operation={} communityId={} status=MATCH",
                    operation, communityId);
        }
    }

    public void recordMismatch(String operation, Long communityId, List<String> differences) {
        comparisons.increment();
        mismatches.increment();
        List<String> safeDifferences = differences == null ? List.of() : differences;
        List<String> preview = safeDifferences.stream()
                .limit(MAX_LOGGED_DIFFERENCES)
                .toList();
        log.warn("[social-hub-dual-run] operation={} communityId={} status=MISMATCH differenceCount={} differences={}",
                operation, communityId, safeDifferences.size(), preview);
    }

    public void recordError(String operation, Long communityId, Throwable error) {
        comparisons.increment();
        errors.increment();
        log.warn("[social-hub-dual-run] operation={} communityId={} status=ERROR errorType={} error={}",
                operation, communityId,
                error != null ? error.getClass().getSimpleName() : "Unknown",
                error != null ? error.getMessage() : null);
    }

    public Snapshot snapshot() {
        return new Snapshot(
                comparisons.sum(),
                matches.sum(),
                mismatches.sum(),
                errors.sum()
        );
    }

    public void reset() {
        comparisons.reset();
        matches.reset();
        mismatches.reset();
        errors.reset();
    }

    public record Snapshot(long comparisons, long matches, long mismatches, long errors) {
    }
}
