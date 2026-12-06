package com.manacommunity.api.finance.office;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OfflinePaymentClaimRepository extends JpaRepository<OfflinePaymentClaim, Long> {

    List<OfflinePaymentClaim> findByCommunityIdOrderByCreatedAtDesc(Long communityId);

    List<OfflinePaymentClaim> findByCommunityIdAndStatusOrderByCreatedAtAsc(Long communityId, OfflinePaymentClaim.Status status);

    List<OfflinePaymentClaim> findByCommunityIdAndResidentIdOrderByCreatedAtDesc(Long communityId, Long residentId);

    List<OfflinePaymentClaim> findByInvoiceIdAndStatus(Long invoiceId, OfflinePaymentClaim.Status status);
}
