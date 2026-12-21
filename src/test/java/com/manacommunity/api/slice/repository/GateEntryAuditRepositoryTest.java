package com.manacommunity.api.slice.repository;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.support.BaseRepositoryTest;
import com.manacommunity.api.support.TestDataBuilder;
import com.manacommunity.api.sync.GateEntryAudit;
import com.manacommunity.api.sync.GateEntryAuditRepository;
import com.manacommunity.api.sync.SyncEnums.SyncEntityType;
import com.manacommunity.api.sync.SyncEnums.SyncStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Gate entry numbers")
class GateEntryAuditRepositoryTest extends BaseRepositoryTest {

    @Autowired private TestEntityManager em;
    @Autowired private GateEntryAuditRepository repository;

    private Community community;

    private void record(long seq, SyncStatus status) {
        repository.save(GateEntryAudit.builder().community(community).deviceId("a").localSeq(seq)
                .clientMutationId("m" + seq).entityType(SyncEntityType.VISITOR_PASS)
                .occurredAt(LocalDateTime.now()).reconciledAt(LocalDateTime.now()).syncStatus(status).build());
    }

    private boolean used(Long communityId, String deviceId, long seq) {
        return repository.existsByCommunityIdAndDeviceIdAndLocalSeqAndSyncStatusNot(
                communityId, deviceId, seq, SyncStatus.REJECTED_REPLAY);
    }

    @Test
    @DisplayName("A number counts as used once recorded by that tablet, but not if that upload was refused")
    void findsUsedNumbers() {
        community = em.persistAndFlush(TestDataBuilder.community(null, "INVITE123"));
        record(5, SyncStatus.APPLIED);
        record(6, SyncStatus.CONFLICT_ANOMALY_LOGGED);
        record(7, SyncStatus.REJECTED_REPLAY);

        assertThat(used(community.getId(), "a", 5)).isTrue();
        assertThat(used(community.getId(), "a", 6)).isTrue();
        assertThat(used(community.getId(), "a", 7)).isFalse();
        assertThat(used(community.getId(), "a", 3)).isFalse();
        assertThat(used(community.getId(), "b", 5)).isFalse();
        assertThat(used(community.getId() + 1, "a", 5)).isFalse();
    }
}
