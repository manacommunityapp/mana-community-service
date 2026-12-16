package com.manacommunity.api.comm.repository;

import com.manacommunity.api.comm.entity.CommMessageReport;
import com.manacommunity.api.comm.enums.CommReportStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface CommMessageReportRepository extends JpaRepository<CommMessageReport, UUID> {

    List<CommMessageReport> findByCommunityIdOrderByCreatedAtDesc(Long communityId);

    List<CommMessageReport> findByCommunityIdAndStatusOrderByCreatedAtDesc(Long communityId, CommReportStatus status);

    List<CommMessageReport> findAllByOrderByCreatedAtDesc();

    long countByCommunityIdAndStatus(Long communityId, CommReportStatus status);

    long countByStatus(CommReportStatus status);
}
