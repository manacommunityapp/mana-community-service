package com.manacommunity.api.groupbuying.repository;

import com.manacommunity.api.groupbuying.model.BuyingGroupMember;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface BuyingGroupMemberRepository extends JpaRepository<BuyingGroupMember, Long> {
    Optional<BuyingGroupMember> findByGroupIdAndUserId(Long groupId, Long userId);
    List<BuyingGroupMember> findByUserIdAndCommunityId(Long userId, Long communityId);
}
