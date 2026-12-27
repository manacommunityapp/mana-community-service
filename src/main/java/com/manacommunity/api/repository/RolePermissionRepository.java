package com.manacommunity.api.repository;

import com.manacommunity.api.model.RolePermission;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface RolePermissionRepository extends JpaRepository<RolePermission, Long> {

    /**
     * What a role may do in a society: the society's own settings for the role when it has any, otherwise the
     * global ones. Rows with a user are personal grants; they carry the role's name too, so they must be left out.
     */
    @Query("""
            SELECT DISTINCT rp.permissionKey FROM RolePermission rp LEFT JOIN rp.roleEntity r
            WHERE rp.user IS NULL AND UPPER(rp.role) = UPPER(:role)
              AND (r.communityId = :communityId
                OR ((r.id IS NULL OR r.communityId IS NULL) AND NOT EXISTS (
                    SELECT 1 FROM RolePermission own
                    WHERE own.user IS NULL AND UPPER(own.role) = UPPER(:role)
                      AND own.roleEntity.communityId = :communityId)))""")
    List<String> findPermissionKeysForRole(@Param("role") String role, @Param("communityId") Long communityId);

    List<RolePermission> findByUserId(Long userId);
    List<RolePermission> findByUserIdIn(java.util.Collection<Long> userIds);

    /** Personal grants of the accounts that hold a role in a society. */
    @Query("""
            SELECT rp FROM RolePermission rp JOIN FETCH rp.user u
            WHERE u.id IN (SELECT holder.id FROM AppUser holder JOIN holder.userRoles r
                           WHERE UPPER(r.name) = UPPER(:role) AND r.communityId = :communityId)""")
    List<RolePermission> findPersonalGrantsOfHolders(@Param("role") String role, @Param("communityId") Long communityId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM RolePermission rp WHERE rp.user.id = :userId")
    void deleteByUserId(@Param("userId") Long userId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM RolePermission rp WHERE rp.roleEntity.id = :roleId AND rp.user IS NULL")
    void deleteByRoleEntityIdAndUserIsNull(@Param("roleId") Long roleId);

    @Query("SELECT rp FROM RolePermission rp LEFT JOIN FETCH rp.roleEntity WHERE rp.user IS NULL")
    List<RolePermission> findAllRoleTemplatesWithRoleEntity();
}
