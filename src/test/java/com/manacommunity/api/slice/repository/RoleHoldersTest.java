package com.manacommunity.api.slice.repository;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Role;
import com.manacommunity.api.support.BaseRepositoryTest;
import com.manacommunity.api.support.TestDataBuilder;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Who holds a role: it may be stored as a link, in the account's role text, or both. */
class RoleHoldersTest extends BaseRepositoryTest {

    @Autowired AppUserRepository users;
    @Autowired TestEntityManager em;

    private Community own, other;
    private long nextPhone = 9_400_000_000L;

    @BeforeEach
    void societies() {
        own = em.persist(Community.builder().name("Own").type("APARTMENT").active(true).build());
        other = em.persist(Community.builder().name("Other").type("APARTMENT").active(true).build());
    }

    @Test
    void findsARoleStoredOnlyInTheText() {
        AppUser admin = person("ADMIN, USER", own);
        person("SPORTS_ADMIN, USER", own);
        person("ADMIN", other);

        assertThat(users.findByCommunityIdAndUserRoleName(own.getId(), "admin")).containsExactly(admin);
        assertThat(users.countByCommunityIdAndUserRoleName(own.getId(), "admin")).isEqualTo(1);
        assertThat(users.countByUserRoleName("ADMIN")).isEqualTo(2);
        assertThat(users.findByUserRoleName("ADMIN")).hasSize(2);
    }

    @Test
    void countsSomeoneOnceHoweverTheirRolesAreStored() {
        Role admin = em.persist(Role.builder().name("ADMIN").communityId(own.getId()).build());
        Role user = em.persist(Role.builder().name("USER").communityId(own.getId()).build());
        AppUser both = person("ADMIN, USER", own);
        both.setUserRoles(new HashSet<>(Set.of(admin, user)));
        // Saving an account rewrites its role text from its links, so this one is an administrator and nothing else.
        AppUser linked = person("USER", own);
        linked.setUserRoles(new HashSet<>(Set.of(admin)));
        em.flush();

        assertThat(users.countByCommunityIdAndUserRoleName(own.getId(), "ADMIN")).isEqualTo(2);
        assertThat(users.countByUserRoleName("ADMIN")).isEqualTo(2);
        assertThat(users.countByCommunityIdAndUserRoleName(own.getId(), "USER")).isEqualTo(1);
        assertThat(users.findByCommunityIdAndUserRoleName(own.getId(), "ADMIN")).containsExactlyInAnyOrder(both, linked);
    }

    @Test
    void aVisitorBringsOnlyTheRolesThatApplyEverywhere() {
        AppUser visitor = person("ADMIN, USER", own);
        visitor.setRoleCommunityId(other.getId());
        em.flush();

        assertThat(users.countByCommunityIdAndUserRoleName(own.getId(), "ADMIN")).isZero();
        assertThat(users.countByCommunityIdAndUserRoleName(own.getId(), "USER")).isEqualTo(1);
        assertThat(users.countByCommunityIdAndUserRoleName(other.getId(), "ADMIN")).isEqualTo(1);
    }

    @Test
    void ownersAndTenantsAreCountedAmongOtherRoles() {
        for (String role : List.of("OWNER", "OWNER, USER", "TENANT, USER", "USER")) {
            person(role, own);
        }

        assertThat(users.countByCommunityIdAndRoleIgnoreCase(own.getId(), "OWNER")).isEqualTo(2);
        assertThat(users.countByCommunityIdAndRoleIgnoreCase(own.getId(), "tenant")).isEqualTo(1);
    }

    private AppUser person(String role, Community community) {
        AppUser user = TestDataBuilder.appUser(null, "p" + nextPhone + "@example.test", role);
        user.setCommunity(community);
        user.setPhone(String.valueOf(nextPhone++));
        user.setUserRoles(new HashSet<>());
        return em.persistAndFlush(user);
    }
}
