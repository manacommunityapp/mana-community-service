package com.manacommunity.api.commerce.core.repository;

import com.manacommunity.api.commerce.core.model.CommerceReturn;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface CommerceReturnRepository extends JpaRepository<CommerceReturn, Long> {
    Optional<CommerceReturn> findByReturnCode(String returnCode);
    Page<CommerceReturn> findByCustomerUserIdOrderByCreatedAtDesc(Long customerId, Pageable pageable);
    Page<CommerceReturn> findByCommunityIdOrderByCreatedAtDesc(Long communityId, Pageable pageable);
    Page<CommerceReturn> findByCommunityIdAndStatusOrderByCreatedAtDesc(Long communityId, String status, Pageable pageable);
    boolean existsByOrderIdAndStatusIn(Long orderId, java.util.Collection<String> statuses);
}
