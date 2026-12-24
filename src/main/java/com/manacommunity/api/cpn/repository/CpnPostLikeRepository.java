package com.manacommunity.api.cpn.repository;

import com.manacommunity.api.cpn.entity.CpnPostLike;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface CpnPostLikeRepository extends JpaRepository<CpnPostLike, CpnPostLike.Key> {
    boolean existsByPostIdAndUserId(Long postId, Long userId);

    void deleteByPostIdAndUserId(Long postId, Long userId);

    long countByPostId(Long postId);

    @Query("select l.postId, count(l) from CpnPostLike l where l.postId in :ids group by l.postId")
    List<Object[]> countsFor(@Param("ids") Collection<Long> ids);

    @Query("select l.postId from CpnPostLike l where l.userId = :userId and l.postId in :ids")
    List<Long> likedBy(@Param("userId") Long userId, @Param("ids") Collection<Long> ids);
}
