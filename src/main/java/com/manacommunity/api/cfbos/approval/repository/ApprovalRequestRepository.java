package com.manacommunity.api.cfbos.approval.repository;

import com.manacommunity.api.cfbos.approval.entity.ApprovalRequest;
import com.manacommunity.api.cfbos.shared.enums.ApprovalState;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;

@Repository
public interface ApprovalRequestRepository extends JpaRepository<ApprovalRequest, Long> {
    Optional<ApprovalRequest> findByEntityTypeAndEntityId(String entityType, Long entityId);
    List<ApprovalRequest> findByStatus(ApprovalState status);
    List<ApprovalRequest> findByStatusAndCommunityId(ApprovalState status, Long communityId);

    /** Held until the decision commits, so two approvers cannot both decide the same step. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM ApprovalRequest r WHERE r.id = :id")
    Optional<ApprovalRequest> findForDecision(@Param("id") Long id);
    List<ApprovalRequest> findBySubmittedBy(Long submittedBy);
}
