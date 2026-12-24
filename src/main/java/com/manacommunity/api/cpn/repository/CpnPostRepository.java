package com.manacommunity.api.cpn.repository;

import com.manacommunity.api.cpn.entity.CpnPost;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CpnPostRepository extends JpaRepository<CpnPost, Long> {
    List<CpnPost> findTop100ByCommunityIdAndDeletedFalseOrderByCreatedAtDesc(Long communityId);
}
