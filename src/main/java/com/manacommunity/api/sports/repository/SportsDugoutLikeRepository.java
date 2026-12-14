package com.manacommunity.api.sports.repository;

import com.manacommunity.api.sports.model.SportsDugoutLike;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SportsDugoutLikeRepository extends JpaRepository<SportsDugoutLike, Long> {
    Optional<SportsDugoutLike> findByPostIdAndUserId(Long postId, Long userId);
    List<SportsDugoutLike> findByUserIdAndPostIdIn(Long userId, List<Long> postIds);
}
