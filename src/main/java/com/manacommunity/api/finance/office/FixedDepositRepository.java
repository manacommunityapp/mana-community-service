package com.manacommunity.api.finance.office;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface FixedDepositRepository extends JpaRepository<FixedDeposit, Long> {

    List<FixedDeposit> findByCommunityIdOrderByMaturityDateAsc(Long communityId);
}
