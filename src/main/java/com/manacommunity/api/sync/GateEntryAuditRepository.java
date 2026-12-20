package com.manacommunity.api.sync;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface GateEntryAuditRepository extends JpaRepository<GateEntryAudit, Long> {
    boolean existsByCommunityIdAndPassNonce(Long communityId, String passNonce);
    /** Pass REJECTED_REPLAY, so a refused upload cannot use up a number before the real entry arrives. */
    boolean existsByCommunityIdAndDeviceIdAndLocalSeqAndSyncStatusNot(
            Long communityId, String deviceId, Long localSeq, SyncEnums.SyncStatus syncStatus);
    Optional<GateEntryAudit> findByDeviceIdAndClientMutationId(String deviceId, String clientMutationId);
    List<GateEntryAudit> findTop100ByCommunityIdOrderByReconciledAtDesc(Long communityId);
    List<GateEntryAudit> findTop200ByCommunityIdAndResolvedFalseAndSyncStatusInOrderByReconciledAtDesc(
            Long communityId, List<SyncEnums.SyncStatus> statuses);
}
