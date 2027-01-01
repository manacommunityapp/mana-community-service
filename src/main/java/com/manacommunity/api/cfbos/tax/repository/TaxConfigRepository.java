package com.manacommunity.api.cfbos.tax.repository;

import com.manacommunity.api.cfbos.tax.entity.TaxConfig;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface TaxConfigRepository extends JpaRepository<TaxConfig, Long> {

    Optional<TaxConfig> findByCommunityId(Long communityId);

    Optional<TaxConfig> findFirstByCommunityIdIsNullOrderById();

    /** The society's own settings or, until it saves any, the shared ones. */
    default Optional<TaxConfig> forSociety(Long communityId) {
        return (communityId == null ? Optional.<TaxConfig>empty() : findByCommunityId(communityId))
                .or(this::findFirstByCommunityIdIsNullOrderById);
    }
}
