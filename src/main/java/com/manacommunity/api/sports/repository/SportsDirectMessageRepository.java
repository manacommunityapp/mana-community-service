package com.manacommunity.api.sports.repository;

import com.manacommunity.api.sports.model.SportsDirectMessage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface SportsDirectMessageRepository extends JpaRepository<SportsDirectMessage, Long> {

    @Query("SELECT m FROM SportsDirectMessage m WHERE m.communityId = :commId " +
           "AND (m.senderId = :userId OR m.recipientId = :userId) ORDER BY m.createdAt DESC")
    List<SportsDirectMessage> findUserMessages(@Param("commId") Long commId, @Param("userId") Long userId);

    @Query("SELECT m FROM SportsDirectMessage m WHERE m.communityId = :commId " +
           "AND ((m.senderId = :u1 AND m.recipientId = :u2) OR (m.senderId = :u2 AND m.recipientId = :u1)) " +
           "ORDER BY m.createdAt ASC")
    List<SportsDirectMessage> findThread(@Param("commId") Long commId, @Param("u1") Long u1, @Param("u2") Long u2);
}
