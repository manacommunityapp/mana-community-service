package com.manacommunity.api.hrm.repository;

import com.manacommunity.api.hrm.entity.HrOrganization;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface HrOrganizationRepository extends JpaRepository<HrOrganization, Long> {

    interface OrgScope {
        Long getId();
        Long getCommunityId();
    }

    @Query("SELECT o.id AS id, o.communityId AS communityId FROM HrOrganization o ORDER BY o.id")
    List<OrgScope> findAllScopes();

    List<HrOrganization> findByCommunityId(Long communityId);

    Optional<HrOrganization> findByIdAndCommunityId(Long id, Long communityId);
}
