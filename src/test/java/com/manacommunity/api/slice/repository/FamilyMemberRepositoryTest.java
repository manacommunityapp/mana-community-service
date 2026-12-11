package com.manacommunity.api.slice.repository;

import com.manacommunity.api.support.BaseRepositoryTest;
import com.manacommunity.api.support.TestDataBuilder;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.model.FamilyMember;
import com.manacommunity.api.user.repository.FamilyMemberRepository;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("FamilyMemberRepository")
class FamilyMemberRepositoryTest extends BaseRepositoryTest {

    @Autowired FamilyMemberRepository familyMemberRepo;
    @Autowired TestEntityManager em;

    @Test
    @DisplayName("partner search loads the primary user, which the controller reads after the session closes")
    void searchByNameOrFlat_fetchesUser() {
        var community = em.persistAndFlush(TestDataBuilder.community(null, "INVITE123"));
        AppUser user = TestDataBuilder.adminUser();
        user.setId(null);
        user.setCommunity(community);
        user = em.persistAndFlush(user);
        em.persistAndFlush(FamilyMember.builder().user(user).community(community).name("Ravi").build());
        em.clear();

        var found = familyMemberRepo.searchByNameOrFlatInCommunity(community.getId(), "Ravi");

        assertThat(found).hasSize(1);
        assertThat(Hibernate.isInitialized(found.get(0).getUser())).isTrue();
    }
}
