package com.manacommunity.api.forum;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface ContentReportRepository extends JpaRepository<ContentReport, Long> {
    boolean existsByTargetTypeAndTargetIdAndReporterId(String targetType, Long targetId, Long reporterId);
    long countByTargetTypeAndTargetIdAndStatusIn(String targetType, Long targetId, Collection<String> statuses);
    List<ContentReport> findByCommunityIdAndStatusOrderByCreatedAtDesc(Long communityId, String status);
}
