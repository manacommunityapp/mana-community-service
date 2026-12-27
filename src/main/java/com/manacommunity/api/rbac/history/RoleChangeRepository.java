package com.manacommunity.api.rbac.history;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Offers no way to change or delete a row. */
public interface RoleChangeRepository extends Repository<RoleChange, Long> {

    RoleChange save(RoleChange change);

    /**
     * Newest first. A null society means the shared templates.
     *
     * @param line the role's name with a line break on both sides, to find it among those given to or taken from a person
     */
    @Query("""
            SELECT c FROM RoleChange c
            WHERE ((:communityId IS NULL AND c.communityId IS NULL) OR c.communityId = :communityId)
              AND (:role IS NULL OR c.roleName = :role OR LOCATE(:line, c.added) > 0 OR LOCATE(:line, c.removed) > 0)
              AND (:personId IS NULL OR c.personId = :personId)
            ORDER BY c.changedAt DESC, c.id DESC
            """)
    Page<RoleChange> find(@Param("communityId") Long communityId, @Param("role") String role, @Param("line") String line,
                          @Param("personId") Long personId, Pageable pageable);
}
