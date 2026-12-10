package com.manacommunity.api.cpn.repository;

import com.manacommunity.api.cpn.entity.CpnJobReferral;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface CpnJobReferralRepository extends JpaRepository<CpnJobReferral, Long> {
    List<CpnJobReferral> findByCommunityIdInAndActiveTrueOrderByCreatedAtDesc(Collection<Long> communityIds);
}
