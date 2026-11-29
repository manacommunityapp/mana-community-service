package com.manacommunity.api.graph.repository;

import com.manacommunity.api.graph.entity.UserConnection;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserConnectionRepository extends JpaRepository<UserConnection, Long> {

    @Query("""
            SELECT c FROM UserConnection c
            WHERE (c.requesterId = :userId OR c.addresseeId = :userId)
              AND c.status = 'CONNECTED'
            ORDER BY c.createdAt DESC
            """)
    List<UserConnection> findActiveConnectionsForUser(@Param("userId") Long userId);

    @Query("""
            SELECT c FROM UserConnection c
            WHERE (c.requesterId = :userIdA AND c.addresseeId = :userIdB)
               OR (c.requesterId = :userIdB AND c.addresseeId = :userIdA)
            """)
    Optional<UserConnection> findBetweenUsers(@Param("userIdA") Long userIdA, @Param("userIdB") Long userIdB);
}
