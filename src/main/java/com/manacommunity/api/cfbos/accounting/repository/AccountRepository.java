package com.manacommunity.api.cfbos.accounting.repository;

import com.manacommunity.api.cfbos.accounting.entity.Account;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface AccountRepository extends JpaRepository<Account, Long> {
    /** An account shared by every society, from before each had its own. Never another society's. */
    Optional<Account> findByCommunityIdIsNullAndCode(String code);
    Optional<Account> findByCommunityIdAndCode(Long communityId, String code);
    List<Account> findByIsActiveTrue();
    List<Account> findByCommunityIdAndIsActiveTrue(Long communityId);
}
