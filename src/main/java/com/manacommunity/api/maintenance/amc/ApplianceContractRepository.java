package com.manacommunity.api.maintenance.amc;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ApplianceContractRepository extends JpaRepository<ApplianceContract, Long> {
    List<ApplianceContract> findByCommunityIdAndScopeOrderByIdDesc(Long communityId, String scope);

    List<ApplianceContract> findByCommunityIdAndScopeAndOwnerUserIdOrderByIdDesc(Long communityId, String scope,
                                                                                 Long ownerUserId);
}
