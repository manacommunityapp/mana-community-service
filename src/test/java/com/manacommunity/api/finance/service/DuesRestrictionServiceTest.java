package com.manacommunity.api.finance.service;

import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.finance.service.DuesRestrictionService.Restricted;
import com.manacommunity.api.governance.entity.CommunityBylawConfig;
import com.manacommunity.api.governance.repository.CommunityBylawConfigRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.resident.model.CommunityFlat;
import com.manacommunity.api.resident.model.FlatMembership;
import com.manacommunity.api.resident.repository.FlatMembershipRepository;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DuesRestrictionServiceTest {

    private final CommunityBylawConfigRepository bylaws = mock(CommunityBylawConfigRepository.class);
    private final InvoiceRepository invoices = mock(InvoiceRepository.class);
    private final FlatMembershipRepository memberships = mock(FlatMembershipRepository.class);
    private final DuesRestrictionService service = new DuesRestrictionService(bylaws, invoices, memberships);

    private static FlatMembership member(long userId, String type, CommunityFlat flat) {
        AppUser user = mock(AppUser.class);
        when(user.getId()).thenReturn(userId);
        return FlatMembership.builder().flat(flat).user(user).residentType(type).build();
    }

    private void ownerOwes(Integer limitDays) {
        when(bylaws.findByCommunityId(1L)).thenReturn(Optional.of(
                CommunityBylawConfig.builder().communityId(1L).amenityBlockOverdueDays(limitDays).build()));
        CommunityFlat flat = CommunityFlat.builder().id(9L).build();
        List<FlatMembership> household = List.of(member(10, "OWNER", flat), member(11, "FAMILY", flat),
                member(12, "TENANT", flat));
        when(memberships.findByCommunityIdWithFlatAndUser(1L)).thenReturn(household);
        Community community = mock(Community.class);
        when(community.getId()).thenReturn(1L);
        when(invoices.findByResidentIdOrderByGeneratedAtDesc(10L)).thenReturn(List.of(Invoice.builder()
                .community(community).status("UNPAID").totalAmount(new BigDecimal("4000"))
                .dueDate(LocalDate.now().minusDays(100)).build()));
    }

    @Test
    @DisplayName("an owner's household is paused, their tenant is not")
    void householdSharesOwnersDues() {
        ownerOwes(60);

        assertThatThrownBy(() -> service.requireNotBlocked(1L, 11L, Restricted.AMENITY_BOOKING))
                .isInstanceOf(UnauthorizedActionException.class);
        assertThatCode(() -> service.requireNotBlocked(1L, 12L, Restricted.AMENITY_BOOKING))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("nothing is paused unless the society sets a limit, per service")
    void offByDefault() {
        ownerOwes(null);

        assertThatCode(() -> service.requireNotBlocked(1L, 10L, Restricted.AMENITY_BOOKING))
                .doesNotThrowAnyException();
        assertThatCode(() -> service.requireNotBlocked(1L, 10L, Restricted.HELPDESK))
                .doesNotThrowAnyException();
    }
}
