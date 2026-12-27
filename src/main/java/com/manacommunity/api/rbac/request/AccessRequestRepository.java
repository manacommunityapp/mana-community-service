package com.manacommunity.api.rbac.request;

import com.manacommunity.api.rbac.request.AccessRequest.Status;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface AccessRequestRepository extends JpaRepository<AccessRequest, Long> {

    /** Holds the row, so that two administrators cannot both decide it. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM AccessRequest r WHERE r.id = :id")
    Optional<AccessRequest> findForDecision(@Param("id") Long id);

    boolean existsByCommunityIdAndPersonIdAndRoleNameAndStatus(Long communityId, Long personId, String roleName, Status status);

    List<AccessRequest> findTop50ByCommunityIdAndPersonIdOrderByAskedAtDescIdDesc(Long communityId, Long personId);

    /** Open ones first, oldest first among them; then the decided ones, newest first. */
    @Query(value = """
            SELECT r FROM AccessRequest r
            WHERE r.communityId = :communityId AND (:open = FALSE OR r.status = com.manacommunity.api.rbac.request.AccessRequest.Status.PENDING)
            ORDER BY CASE WHEN r.status = com.manacommunity.api.rbac.request.AccessRequest.Status.PENDING THEN 0 ELSE 1 END,
                     CASE WHEN r.status = com.manacommunity.api.rbac.request.AccessRequest.Status.PENDING THEN r.askedAt END ASC,
                     r.decidedAt DESC, r.id DESC
            """, countQuery = """
            SELECT COUNT(r) FROM AccessRequest r
            WHERE r.communityId = :communityId AND (:open = FALSE OR r.status = com.manacommunity.api.rbac.request.AccessRequest.Status.PENDING)
            """)
    Page<AccessRequest> findInSociety(@Param("communityId") Long communityId, @Param("open") boolean open, Pageable pageable);
}
