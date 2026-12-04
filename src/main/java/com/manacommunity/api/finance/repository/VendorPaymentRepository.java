package com.manacommunity.api.finance.repository;

import com.manacommunity.api.finance.entity.VendorPayment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface VendorPaymentRepository extends JpaRepository<VendorPayment, Long> {
    List<VendorPayment> findByCommunityIdOrderByPaymentDateDesc(Long communityId);
    List<VendorPayment> findByCommunityIdAndPaymentTypeOrderByPaymentDateDesc(Long communityId, VendorPayment.PaymentType paymentType);
    Optional<VendorPayment> findByIdAndCommunityId(Long id, Long communityId);
    boolean existsByIdAndCommunityId(Long id, Long communityId);
    List<VendorPayment> findAllByOrderByPaymentDateDesc();
    List<VendorPayment> findByPaymentTypeOrderByPaymentDateDesc(VendorPayment.PaymentType paymentType);
}
