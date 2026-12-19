package com.manacommunity.api.platform.dpdp;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;

public interface DataRightsRequestRepository extends JpaRepository<DataRightsRequest, Long> {

    List<DataRightsRequest> findByResidentId(Long residentId);

    List<DataRightsRequest> findByCommunityIdAndStatus(Long communityId, String status);

    List<DataRightsRequest> findByCommunityIdOrderByCreatedAtDesc(Long communityId);

    @Query(value = """
            SELECT r FROM PlatformDataRightsRequest r
            WHERE r.communityId = :communityId
              AND (:status IS NULL OR r.status = :status)
            ORDER BY r.createdAt DESC, r.id DESC
            """,
            countQuery = """
            SELECT COUNT(r) FROM PlatformDataRightsRequest r
            WHERE r.communityId = :communityId
              AND (:status IS NULL OR r.status = :status)
            """)
    Page<DataRightsRequest> findAdminPage(@Param("communityId") Long communityId,
                                          @Param("status") String status,
                                          Pageable pageable);
}
