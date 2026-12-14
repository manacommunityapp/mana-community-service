package com.manacommunity.api.sports.repository;

import com.manacommunity.api.sports.model.SportsDugoutPost;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SportsDugoutPostRepository extends JpaRepository<SportsDugoutPost, Long> {
    List<SportsDugoutPost> findByCommunityIdOrderByCreatedAtDesc(Long communityId);
    List<SportsDugoutPost> findByCommunityIdAndSportIgnoreCaseOrderByCreatedAtDesc(Long communityId, String sport);
}
