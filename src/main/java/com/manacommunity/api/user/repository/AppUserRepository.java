package com.manacommunity.api.user.repository;

import com.manacommunity.api.user.model.AppUser;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * BUG FIX: Renamed from UserRepository to AppUserRepository to match
 * the AppUser entity (used in SportsEventServiceImpl, SportsAuctionServiceImpl,
 * NotificationScheduler). The old UserRepository worked against the
 * legacy User entity (String PK / "users" table) which conflicts with
 * the schema's app_user table (Long PK).
 *
 * Changed PK type to Long matching AppUser.id (BIGSERIAL).
 * Added findByPhone for duplicate-phone check during registration.
 */
@Repository
public interface AppUserRepository extends JpaRepository<AppUser, Long>, org.springframework.data.jpa.repository.JpaSpecificationExecutor<AppUser> {
    @Query("SELECT u FROM AppUser u LEFT JOIN FETCH u.community WHERE u.id = :userId")
    Optional<AppUser> findByIdWithCommunity(@Param("userId") Long userId);

    Optional<AppUser> findByEmail(String email);
    Optional<AppUser> findByEmailIgnoreCase(String email);
    Optional<AppUser> findByPhone(String phone);
    boolean existsByEmail(String email);
    boolean existsByEmailIgnoreCase(String email);
    boolean existsByPhone(String phone);
    java.util.List<AppUser> findByCommunityIdAndFullNameContainingIgnoreCase(Long communityId, String query);

    interface CommunityMemberSummary {
        Long getId();
        String getFullName();
        String getEmail();
        String getFlatNo();
    }

    @Query("""
            SELECT COUNT(u),
                   SUM(CASE WHEN UPPER(u.kycStatus) = 'PENDING' THEN 1 ELSE 0 END),
                   SUM(CASE WHEN u.isActive = true AND UPPER(u.kycStatus) = 'VERIFIED' THEN 1 ELSE 0 END),
                   SUM(CASE WHEN u.isActive = false THEN 1 ELSE 0 END),
                   SUM(CASE WHEN u.createdAt > :monthStart THEN 1 ELSE 0 END)
            FROM AppUser u WHERE u.community.id = :communityId
            """)
    Object[] getAdminStatsForCommunity(@Param("communityId") Long communityId,
                                       @Param("monthStart") java.time.LocalDateTime monthStart);

    @Query("""
            SELECT u.id AS id, u.fullName AS fullName, u.email AS email, u.flatNo AS flatNo
            FROM AppUser u WHERE u.community.id = :communityId AND u.id IN :ids
            """)
    List<CommunityMemberSummary> findCommunityMemberSummariesByCommunityIdAndIdIn(
            @Param("communityId") Long communityId, @Param("ids") List<Long> ids);

    @Query(value = """
            SELECT u FROM AppUser u
            WHERE u.community.id = :communityId
              AND (:search IS NULL OR :search = '' OR
                   LOWER(u.fullName) LIKE LOWER(CONCAT('%', :search, '%')) OR
                   LOWER(u.email) LIKE LOWER(CONCAT('%', :search, '%')) OR
                   LOWER(u.phone) LIKE LOWER(CONCAT('%', :search, '%')) OR
                   LOWER(u.flatNo) LIKE LOWER(CONCAT('%', :search, '%')) OR
                   LOWER(u.block) LIKE LOWER(CONCAT('%', :search, '%')))
              AND (:status IS NULL OR :status = '' OR :status = 'ALL'
                   OR :status NOT IN ('PENDING', 'ACTIVE', 'SUSPENDED')
                   OR (:status = 'PENDING' AND UPPER(u.kycStatus) = 'PENDING')
                   OR (:status = 'ACTIVE' AND u.isActive = true AND UPPER(u.kycStatus) = 'VERIFIED')
                   OR (:status = 'SUSPENDED' AND u.isActive = false))
            """,
            countQuery = """
            SELECT COUNT(u) FROM AppUser u
            WHERE u.community.id = :communityId
              AND (:search IS NULL OR :search = '' OR
                   LOWER(u.fullName) LIKE LOWER(CONCAT('%', :search, '%')) OR
                   LOWER(u.email) LIKE LOWER(CONCAT('%', :search, '%')) OR
                   LOWER(u.phone) LIKE LOWER(CONCAT('%', :search, '%')) OR
                   LOWER(u.flatNo) LIKE LOWER(CONCAT('%', :search, '%')) OR
                   LOWER(u.block) LIKE LOWER(CONCAT('%', :search, '%')))
              AND (:status IS NULL OR :status = '' OR :status = 'ALL'
                   OR :status NOT IN ('PENDING', 'ACTIVE', 'SUSPENDED')
                   OR (:status = 'PENDING' AND UPPER(u.kycStatus) = 'PENDING')
                   OR (:status = 'ACTIVE' AND u.isActive = true AND UPPER(u.kycStatus) = 'VERIFIED')
                   OR (:status = 'SUSPENDED' AND u.isActive = false))
            """)
    Page<AppUser> findAdminMembers(@Param("communityId") Long communityId,
                                   @Param("status") String status,
                                   @Param("search") String search,
                                   Pageable pageable);

    @Query("""
            SELECT u FROM AppUser u
            WHERE u.community.id = :communityId
              AND (
                   LOWER(u.fullName) LIKE LOWER(CONCAT('%', :query, '%')) OR
                   LOWER(u.flatNo) LIKE LOWER(CONCAT('%', :query, '%')) OR
                   LOWER(u.block) LIKE LOWER(CONCAT('%', :query, '%')) OR
                   LOWER(CONCAT(COALESCE(u.block, ''), ' ', COALESCE(u.flatNo, ''))) LIKE LOWER(CONCAT('%', :query, '%')) OR
                   LOWER(CONCAT(COALESCE(u.block, ''), '-', COALESCE(u.flatNo, ''))) LIKE LOWER(CONCAT('%', :query, '%'))
              )
            """)
    java.util.List<AppUser> searchCommunityMembers(@Param("communityId") Long communityId, @Param("query") String query);
    java.util.Optional<AppUser> findFirstByCommunityIdAndFullNameIgnoreCase(Long communityId, String fullName);
    java.util.List<AppUser> findByCommunityId(Long communityId);
    Page<AppUser> findByCommunityId(Long communityId, Pageable pageable);

    @Query("""
            SELECT u FROM AppUser u
            WHERE u.community.id = :communityId
              AND (:search IS NULL OR :search = '' OR
                   LOWER(u.fullName) LIKE LOWER(CONCAT('%', :search, '%')) OR
                   LOWER(u.email) LIKE LOWER(CONCAT('%', :search, '%')) OR
                   LOWER(u.phone) LIKE LOWER(CONCAT('%', :search, '%')) OR
                   LOWER(u.flatNo) LIKE LOWER(CONCAT('%', :search, '%')) OR
                   LOWER(u.block) LIKE LOWER(CONCAT('%', :search, '%')))
            """)
    Page<AppUser> searchCommunityUsersSummary(
            @Param("communityId") Long communityId,
            @Param("search")      String search,
            Pageable pageable);

    java.util.List<AppUser> findByCommunityIdAndIsActiveTrue(Long communityId);
    Page<AppUser> findByKycStatus(String kycStatus, Pageable pageable);
    Page<AppUser> findByCommunityIdAndKycStatus(Long communityId, String kycStatus, Pageable pageable);
    long countByKycStatus(String kycStatus);
    long countByCommunityIdAndKycStatus(Long communityId, String kycStatus);
    long countByCommunityId(Long communityId);
    @Query("""
            SELECT COUNT(DISTINCT u.id) FROM AppUser u
            LEFT JOIN FlatMembership fm ON fm.user.id = u.id
            WHERE u.community.id = :communityId
               OR (fm.flat.community.id = :communityId AND UPPER(COALESCE(fm.appAccessStatus, '')) <> 'REVOKED')
            """)
    long countCommunityMembersIncludingFlatMemberships(@Param("communityId") Long communityId);
    long countByCommunityIdAndOccupancyStatusIgnoreCase(Long communityId, String occupancyStatus);
    long countByCommunityIdAndOccupancyStatusIgnoreCaseAndIsActiveTrue(Long communityId, String occupancyStatus);
    long countByIsActiveTrue();
    long countByCommunityIdAndIsActiveTrue(Long communityId);

    @Query("SELECT u.role, COUNT(u.id) FROM AppUser u WHERE u.community.id = :communityId GROUP BY u.role")
    List<Object[]> countByRoleGroupedForCommunity(@Param("communityId") Long communityId);

    @Query("""
            SELECT UPPER(u.occupancyStatus), COUNT(u.id) FROM AppUser u
            WHERE u.community.id = :communityId AND u.isActive = true
              AND UPPER(u.occupancyStatus) IN ('OWNER', 'TENANT')
            GROUP BY UPPER(u.occupancyStatus)
            """)
    List<Object[]> countActiveOwnersAndTenants(@Param("communityId") Long communityId);

    @Query("SELECT u.role, COUNT(u.id) FROM AppUser u GROUP BY u.role")
    List<Object[]> countByRoleGrouped();
    boolean existsByCommunityIdAndBlockIgnoreCaseAndFlatNoIgnoreCase(Long communityId, String block, String flatNo);

    /** Active members of a society: those currently in it, and those with a flat there who have switched to another. */
    @Query("""
            SELECT u.id FROM AppUser u
            WHERE u.isActive = true
              AND (u.community.id = :communityId
                   OR EXISTS (SELECT 1 FROM FlatMembership fm
                              WHERE fm.user.id = u.id AND fm.flat.community.id = :communityId
                                AND UPPER(fm.appAccessStatus) <> 'REVOKED'))
            ORDER BY u.id
            """)
    List<Long> findActiveMemberIds(@Param("communityId") Long communityId);

    /** {@link #findActiveMemberIds} narrowed to one tower, by the member's profile or by their flat. */
    @Query("""
            SELECT u.id FROM AppUser u
            WHERE u.isActive = true
              AND ((u.community.id = :communityId
                    AND (UPPER(TRIM(u.tower)) = UPPER(:tower) OR UPPER(TRIM(u.block)) = UPPER(:tower)))
                   OR EXISTS (SELECT 1 FROM FlatMembership fm
                              WHERE fm.user.id = u.id AND fm.flat.community.id = :communityId
                                AND UPPER(TRIM(fm.flat.towerBlock)) = UPPER(:tower)
                                AND UPPER(fm.appAccessStatus) <> 'REVOKED'))
            ORDER BY u.id
            """)
    List<Long> findActiveMemberIdsInTower(@Param("communityId") Long communityId, @Param("tower") String tower);

    /**
     * Active staff to alert in an emergency. Looks at both the role table and the role text, because changing a
     * member's role from the admin member list writes only the text, and a guard must not be missed for that.
     */
    @Query("""
            SELECT DISTINCT u FROM AppUser u
            LEFT JOIN u.userRoles r
            WHERE u.isActive = true
              AND ((UPPER(r.name) = UPPER(:roleName)
                    AND (u.roleCommunityId = :communityId
                         OR (u.community.id = :communityId
                             AND (u.roleCommunityId IS NULL OR r.communityId = :communityId))))
                   OR (CONCAT(',', REPLACE(UPPER(u.role), ' ', ''), ',') LIKE CONCAT('%,', UPPER(:roleName), ',%')
                       AND (u.roleCommunityId = :communityId
                            OR (u.roleCommunityId IS NULL AND u.community.id = :communityId)))
                   OR EXISTS (SELECT 1 FROM TemporaryRole t WHERE t.personId = u.id AND t.communityId = :communityId
                              AND UPPER(t.roleName) = UPPER(:roleName) AND t.closedAt IS NULL
                              AND t.startsAt <= LOCAL DATETIME AND t.endsAt > LOCAL DATETIME))
            """)
    List<AppUser> findActiveStaffToAlert(@Param("communityId") Long communityId, @Param("roleName") String roleName);

    /**
     * The account's role text ("ADMIN, USER") names the role. Some accounts hold a role only there,
     * with no {@code app_user_roles} row.
     */
    String ROLE_TEXT_NAMES_IT = """
             LOCATE(CONCAT(',', REPLACE(UPPER(:roleName), ' ', ''), ','),
                    CONCAT(',', REPLACE(UPPER(u.role), ' ', ''), ',')) > 0 """;

    String HOLDS_ROLE_IN_COMMUNITY = """
             FROM AppUser u
            LEFT JOIN u.userRoles r
            WHERE (UPPER(r.name) = UPPER(:roleName)
              AND (u.roleCommunityId = :communityId
                   OR (u.community.id = :communityId
                       AND (u.roleCommunityId IS NULL OR r.communityId = :communityId
                            OR UPPER(r.name) IN ('USER', 'MEMBER', 'RESIDENT')))))
               OR (""" + ROLE_TEXT_NAMES_IT + """
              AND (u.roleCommunityId = :communityId
                   OR (u.community.id = :communityId
                       AND (u.roleCommunityId IS NULL OR UPPER(:roleName) IN ('USER', 'MEMBER', 'RESIDENT')))))
               OR EXISTS (SELECT 1 FROM TemporaryRole t WHERE t.personId = u.id AND t.communityId = :communityId
                          AND UPPER(t.roleName) = UPPER(:roleName) AND t.closedAt IS NULL
                          AND t.startsAt <= LOCAL DATETIME AND t.endsAt > LOCAL DATETIME)
            """;

    /**
     * Returns every user in the given community who holds the specified role: by a link in
     * {@code app_user_roles}, in the account's role text, or for now only. Case-insensitive.
     */
    @Query("SELECT DISTINCT u" + HOLDS_ROLE_IN_COMMUNITY)
    List<AppUser> findByCommunityIdAndUserRoleName(
            @Param("communityId") Long communityId,
            @Param("roleName")    String roleName);

    /**
     * Returns every user (across all communities) who holds the specified role, by a link in
     * {@code app_user_roles} or in the account's role text (SUPER_ADMIN view).
     */
    @Query("SELECT DISTINCT u FROM AppUser u LEFT JOIN u.userRoles r WHERE UPPER(r.name) = UPPER(:roleName) OR "
            + ROLE_TEXT_NAMES_IT)
    List<AppUser> findByUserRoleName(@Param("roleName") String roleName);

    /** How many people {@link #findByCommunityIdAndUserRoleName} finds, without loading them. */
    @Query("SELECT COUNT(DISTINCT u.id)" + HOLDS_ROLE_IN_COMMUNITY)
    long countByCommunityIdAndUserRoleName(
            @Param("communityId") Long communityId,
            @Param("roleName")    String roleName);

    /** How many people {@link #findByUserRoleName} finds, without loading them. */
    @Query("SELECT COUNT(DISTINCT u.id) FROM AppUser u LEFT JOIN u.userRoles r WHERE UPPER(r.name) = UPPER(:roleName) OR "
            + ROLE_TEXT_NAMES_IT)
    long countByUserRoleName(@Param("roleName") String roleName);

    /**
     * Count users in a community whose {@code role} text names the given role, alone or among others,
     * case-insensitive.  Used by the Community Manager dashboard to split
     * residents into OWNER vs TENANT.
     */
    @Query("SELECT COUNT(u) FROM AppUser u WHERE u.community.id = :communityId AND " + ROLE_TEXT_NAMES_IT)
    long countByCommunityIdAndRoleIgnoreCase(
            @Param("communityId") Long communityId,
            @Param("roleName") String role);

    @Query("SELECT u.community.id, COUNT(u.id) FROM AppUser u WHERE u.isActive = true AND u.community IS NOT NULL GROUP BY u.community.id")
    List<Object[]> countActiveMembersByCommunity();

    @Query("""
            SELECT u FROM AppUser u 
            WHERE u.community.id = :communityId 
              AND (
                LOWER(TRIM(u.flatNo)) = LOWER(TRIM(:flatNo)) 
                OR LOWER(CONCAT(COALESCE(TRIM(u.block), ''), '-', COALESCE(TRIM(u.flatNo), ''))) = LOWER(TRIM(:flatNo))
                OR LOWER(CONCAT(COALESCE(TRIM(u.block), ''), ' ', COALESCE(TRIM(u.flatNo), ''))) = LOWER(TRIM(:flatNo))
              )
            ORDER BY u.id ASC
            """)
    List<AppUser> findByCommunityIdAndFlatNoQuery(@Param("communityId") Long communityId, @Param("flatNo") String flatNo);

    List<AppUser> findByFlatNoIgnoreCase(String flatNo);

    List<AppUser> findByRoleEntityId(Long roleId);

    /**
     * Accounts whose roles are kept in this society and are more than the everyday ones, or that have permissions given
     * to them individually.
     * @param everyday role texts to leave out, in upper case and without spaces
     */
    @Query("""
            SELECT u FROM AppUser u
            WHERE (u.roleCommunityId = :communityId OR (u.roleCommunityId IS NULL AND u.community.id = :communityId))
              AND ((u.role IS NOT NULL AND UPPER(REPLACE(u.role, ' ', '')) NOT IN :everyday)
                   OR EXISTS (SELECT 1 FROM RolePermission p WHERE p.user = u))
            """)
    List<AppUser> findHoldersToReview(@Param("communityId") Long communityId, @Param("everyday") java.util.Collection<String> everyday);

    /** Holding a role until a date, or from a date to come. @param communityId null for every society */
    @Query("""
            SELECT COUNT(t) FROM TemporaryRole t
            WHERE UPPER(t.roleName) = UPPER(:roleName) AND t.closedAt IS NULL AND t.endsAt > LOCAL DATETIME
              AND (:communityId IS NULL OR t.communityId = :communityId)
            """)
    long countTemporaryHoldersOfRole(@Param("roleName") String roleName, @Param("communityId") Long communityId);

    @Query("SELECT COUNT(DISTINCT u) FROM AppUser u LEFT JOIN u.userRoles r WHERE r.id = :roleId OR u.roleEntity.id = :roleId")
    long countHoldersOfRole(@Param("roleId") Long roleId);
}
