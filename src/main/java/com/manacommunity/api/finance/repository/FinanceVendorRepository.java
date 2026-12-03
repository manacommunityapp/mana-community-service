package com.manacommunity.api.finance.repository;

import com.manacommunity.api.finance.entity.FinanceVendor;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FinanceVendorRepository extends JpaRepository<FinanceVendor, Long> {
    List<FinanceVendor> findByCommunityIdOrderByNameAsc(Long communityId);
    Optional<FinanceVendor> findByIdAndCommunityId(Long id, Long communityId);
    boolean existsByIdAndCommunityId(Long id, Long communityId);
    List<FinanceVendor> findAllByOrderByNameAsc();
}
