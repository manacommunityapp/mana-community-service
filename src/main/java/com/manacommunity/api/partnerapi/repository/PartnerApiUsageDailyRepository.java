package com.manacommunity.api.partnerapi.repository;

import com.manacommunity.api.partnerapi.entity.PartnerApiUsageDaily;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.Optional;

@Repository
public interface PartnerApiUsageDailyRepository extends JpaRepository<PartnerApiUsageDaily, Long> {
    Optional<PartnerApiUsageDaily> findByPartnerIdAndUsageDate(String partnerId, LocalDate usageDate);
}
