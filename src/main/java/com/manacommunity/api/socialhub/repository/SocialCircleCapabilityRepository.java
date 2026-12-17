package com.manacommunity.api.socialhub.repository;

import com.manacommunity.api.socialhub.entity.SocialCircleCapability;
import com.manacommunity.api.socialhub.entity.SocialCircleCapabilityId;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface SocialCircleCapabilityRepository extends JpaRepository<SocialCircleCapability, SocialCircleCapabilityId> {

    List<SocialCircleCapability> findByCircleId(Long circleId);

    List<SocialCircleCapability> findByCircleIdIn(Collection<Long> circleIds);

    Optional<SocialCircleCapability> findByCircleIdAndCapabilityCode(Long circleId, String capabilityCode);
}
