package com.manacommunity.api.finance.service;

import com.manacommunity.api.resident.model.CommunityFlat;
import com.manacommunity.api.resident.model.FlatMembership;
import com.manacommunity.api.resident.repository.FlatMembershipRepository;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BillableUnitResolutionTest {

    @Mock FlatMembershipRepository membershipRepository;
    @InjectMocks CanonicalBillingHelper helper;

    private static AppUser user(long id, String block, String flatNo) {
        return AppUser.builder().id(id).block(block).flatNo(flatNo).fullName("U" + id).build();
    }

    private static CommunityFlat flat(long id, String block, String number, String area) {
        return CommunityFlat.builder().id(id).towerBlock(block).flatNumber(number)
                .udsSqft(new BigDecimal(area)).build();
    }

    private static FlatMembership member(AppUser user, CommunityFlat flat, String type, boolean primary) {
        return FlatMembership.builder().user(user).flat(flat).residentType(type)
                .isPrimaryResident(primary).build();
    }

    @Test
    @DisplayName("a household gets one bill, sent to the owner, and staff without a flat get none")
    void oneBillPerFlatToTheOwner() {
        AppUser tenant = user(1, "A", "204");
        AppUser owner = user(2, null, null);
        AppUser child = user(3, "A", "A-204");
        AppUser admin = user(4, null, null);
        CommunityFlat flat = flat(10, "A", "204", "1450.00");
        when(membershipRepository.findByCommunityIdWithFlatAndUser(5L)).thenReturn(List.of(
                member(tenant, flat, "TENANT", true), member(owner, flat, "OWNER", false),
                member(child, flat, "FAMILY_MEMBER", false)));

        List<CanonicalBillingHelper.BillableUnit> units =
                helper.resolveBillableUnits(5L, List.of(tenant, owner, child, admin));

        assertThat(units).hasSize(1);
        assertThat(units.get(0).billedTo()).isSameAs(owner);
        assertThat(units.get(0).flatLabel()).isEqualTo("A-204");
        assertThat(units.get(0).areaSqft()).isEqualByComparingTo("1450");
    }

    @Test
    @DisplayName("an owner of two flats gets a bill for each")
    void ownerOfTwoFlatsIsBilledTwice() {
        AppUser owner = user(2, null, null);
        when(membershipRepository.findByCommunityIdWithFlatAndUser(5L)).thenReturn(List.of(
                member(owner, flat(10, "A", "101", "900"), "OWNER", true),
                member(owner, flat(11, "B", "101", "1100"), "OWNER", true)));

        assertThat(helper.resolveBillableUnits(5L, List.of(owner)))
                .extracting(CanonicalBillingHelper.BillableUnit::flatLabel)
                .containsExactly("A-101", "B-101");
    }

    @Test
    @DisplayName("accounts known only by flat number are grouped, and covered flats are not billed again")
    void groupsAccountsByFlatNumber() {
        AppUser member = user(1, "A", "204");
        AppUser relativeWithoutMembership = user(2, "A", "204");
        AppUser first = user(3, "C", "7");
        AppUser second = user(4, "C", "C-7");
        when(membershipRepository.findByCommunityIdWithFlatAndUser(5L)).thenReturn(List.of(
                member(member, flat(10, "A", "204", "1000"), "OWNER", true)));

        assertThat(helper.resolveBillableUnits(5L, List.of(member, relativeWithoutMembership, first, second)))
                .extracting(u -> u.billedTo().getId())
                .containsExactly(1L, 3L);
    }
}
