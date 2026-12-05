package com.manacommunity.api.noticeboard.unit;

import com.manacommunity.api.noticeboard.engine.NoticeEngine;
import com.manacommunity.api.noticeboard.entity.Notice;
import com.manacommunity.api.noticeboard.service.NoticeAudienceResolver;
import com.manacommunity.api.resident.model.CommunityFlat;
import com.manacommunity.api.resident.model.FlatMembership;
import com.manacommunity.api.resident.repository.FlatMembershipRepository;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NoticeAudienceResolverTest {

    @Mock FlatMembershipRepository membershipRepository;

    private NoticeAudienceResolver resolver;

    private final AppUser owner = AppUser.builder().id(1L).fullName("Owner").build();
    private final AppUser tenant = AppUser.builder().id(2L).fullName("Tenant").build();
    private final AppUser flatless = AppUser.builder().id(3L).fullName("No flat").build();

    @BeforeEach
    void setUp() {
        resolver = new NoticeAudienceResolver(new NoticeEngine(), membershipRepository);
        when(membershipRepository.findByCommunityIdWithFlatAndUser(5L)).thenReturn(List.of(
                member(owner, "OWNER", "A"), member(tenant, "TENANT", "B")));
    }

    private static FlatMembership member(AppUser user, String type, String block) {
        return FlatMembership.builder().user(user).residentType(type)
                .flat(CommunityFlat.builder().towerBlock(block).flatNumber("101").build()).build();
    }

    private List<AppUser> recipients(Notice.TargetAudience audience, String block) {
        Notice notice = Notice.builder().targetAudience(audience).targetBlock(block)
                .status(Notice.NoticeStatus.PUBLISHED).build();
        return resolver.recipients(notice, 5L, List.of(owner, tenant, flatless));
    }

    @Test
    @DisplayName("owners-only reaches owners")
    void ownersOnly() {
        assertThat(recipients(Notice.TargetAudience.OWNERS_ONLY, null)).containsExactly(owner);
    }

    @Test
    @DisplayName("tenants-only reaches tenants")
    void tenantsOnly() {
        assertThat(recipients(Notice.TargetAudience.TENANTS_ONLY, null)).containsExactly(tenant);
    }

    @Test
    @DisplayName("a block notice reaches the residents of that block")
    void blockSpecific() {
        assertThat(recipients(Notice.TargetAudience.BLOCK_SPECIFIC, "b")).containsExactly(tenant);
    }
}
