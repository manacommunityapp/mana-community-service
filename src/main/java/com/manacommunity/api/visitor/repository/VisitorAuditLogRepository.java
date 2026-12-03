package com.manacommunity.api.visitor.repository;

import com.manacommunity.api.visitor.entity.VisitorAuditLog;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface VisitorAuditLogRepository extends JpaRepository<VisitorAuditLog, Long> {
    List<VisitorAuditLog> findByVisitorPassIdOrderByTimestampDesc(Long visitorPassId);
    List<VisitorAuditLog> findTop50ByOrderByTimestampDesc();

    @Query("""
            SELECT l FROM VisitorAuditLog l
            WHERE l.visitorPassId IN (SELECT vp.id FROM VisitorPass vp WHERE vp.community.id = :communityId)
            ORDER BY l.timestamp DESC
            """)
    List<VisitorAuditLog> findTopByCommunityIdOrderByTimestampDesc(@Param("communityId") Long communityId, Pageable pageable);
}
