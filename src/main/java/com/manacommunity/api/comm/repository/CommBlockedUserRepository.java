package com.manacommunity.api.comm.repository;

import com.manacommunity.api.comm.entity.CommBlockedUser;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CommBlockedUserRepository extends JpaRepository<CommBlockedUser, UUID> {

    Optional<CommBlockedUser> findByBlockerUserIdAndBlockedUserId(Long blockerUserId, Long blockedUserId);

    List<CommBlockedUser> findByBlockerUserIdOrderByCreatedAtDesc(Long blockerUserId);

    @Query("""
            SELECT COUNT(b) > 0 FROM CommBlockedUser b
            WHERE (b.blockerUserId = :userA AND b.blockedUserId = :userB)
               OR (b.blockerUserId = :userB AND b.blockedUserId = :userA)
            """)
    boolean isBlockedEitherWay(@Param("userA") Long userA, @Param("userB") Long userB);
}
