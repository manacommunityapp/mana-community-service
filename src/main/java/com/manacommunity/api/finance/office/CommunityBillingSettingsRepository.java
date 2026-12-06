package com.manacommunity.api.finance.office;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CommunityBillingSettingsRepository extends JpaRepository<CommunityBillingSettings, Long> {

    List<CommunityBillingSettings> findByLateFeeTypeNot(String lateFeeType);

    List<CommunityBillingSettings> findByAutoUseAdvanceTrue();
}
