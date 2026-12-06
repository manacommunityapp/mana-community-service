package com.manacommunity.api.finance.office;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SocietyDepositRepository extends JpaRepository<SocietyDeposit, Long> {

    List<SocietyDeposit> findByCommunityIdOrderByReceivedOnDescIdDesc(Long communityId);

    List<SocietyDeposit> findByCommunityIdAndStatus(Long communityId, SocietyDeposit.Status status);
}
