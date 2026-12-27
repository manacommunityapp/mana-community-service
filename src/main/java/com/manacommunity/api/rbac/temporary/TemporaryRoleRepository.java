package com.manacommunity.api.rbac.temporary;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TemporaryRoleRepository extends JpaRepository<TemporaryRole, Long> {

    /** Holds the row, so that two changes to it happen one after the other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM TemporaryRole t WHERE t.id = :id AND t.closedAt IS NULL")
    Optional<TemporaryRole> findOpenForChange(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT t FROM TemporaryRole t WHERE t.communityId = :communityId AND t.personId = :personId
              AND t.roleName = :roleName AND t.closedAt IS NULL
            """)
    Optional<TemporaryRole> findOpenForChange(@Param("communityId") Long communityId, @Param("personId") Long personId,
                                              @Param("roleName") String roleName);

    /** Those that apply now or will later, soonest to end first. */
    @Query("""
            SELECT t FROM TemporaryRole t WHERE t.communityId = :communityId AND t.closedAt IS NULL AND t.endsAt > :now
              AND (:personId IS NULL OR t.personId = :personId)
            ORDER BY t.endsAt, t.id
            """)
    List<TemporaryRole> findCurrent(@Param("communityId") Long communityId, @Param("personId") Long personId,
                                    @Param("now") LocalDateTime now);

    @Query("SELECT t.id FROM TemporaryRole t WHERE t.closedAt IS NULL AND t.endsAt <= :now ORDER BY t.endsAt")
    List<Long> findRunOut(@Param("now") LocalDateTime now);

    @Query("SELECT t.id FROM TemporaryRole t WHERE t.closedAt IS NULL AND t.remindedAt IS NULL AND t.endsAt > :now AND t.endsAt <= :before")
    List<Long> findToRemind(@Param("now") LocalDateTime now, @Param("before") LocalDateTime before);

    /** For roles the person has been given for good. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE TemporaryRole t SET t.closedAt = :now
            WHERE t.communityId = :communityId AND t.personId = :personId AND t.roleName IN :roleNames AND t.closedAt IS NULL
            """)
    void closeAll(@Param("communityId") Long communityId, @Param("personId") Long personId,
                  @Param("roleNames") Collection<String> roleNames, @Param("now") LocalDateTime now);
}
