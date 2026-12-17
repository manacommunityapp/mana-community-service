package com.manacommunity.api.socialhub.repository;

import com.manacommunity.api.socialhub.entity.SocialCircleLegacyMap;
import com.manacommunity.api.socialhub.entity.SocialCircleLegacyMapId;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SocialCircleLegacyMapRepository extends JpaRepository<SocialCircleLegacyMap, SocialCircleLegacyMapId> {

    Optional<SocialCircleLegacyMap> findBySourceSystemAndSourceId(String sourceSystem, Long sourceId);

    List<SocialCircleLegacyMap> findByCircleId(Long circleId);

    List<SocialCircleLegacyMap> findBySourceSystem(String sourceSystem);
}
