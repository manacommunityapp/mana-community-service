package com.manacommunity.api.finance.repository;

import com.manacommunity.api.finance.entity.LedgerCustomer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface LedgerCustomerRepository extends JpaRepository<LedgerCustomer, Long> {
    List<LedgerCustomer> findByCommunityIdOrderByNameAsc(Long communityId);
    Optional<LedgerCustomer> findByIdAndCommunityId(Long id, Long communityId);
    boolean existsByIdAndCommunityId(Long id, Long communityId);
    List<LedgerCustomer> findAllByOrderByNameAsc();
}
