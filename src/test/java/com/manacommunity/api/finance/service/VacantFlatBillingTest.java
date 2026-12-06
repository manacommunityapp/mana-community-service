package com.manacommunity.api.finance.service;

import com.manacommunity.api.resident.model.CommunityFlat;
import com.manacommunity.api.resident.model.FlatMembership;
import com.manacommunity.api.resident.repository.FlatMembershipRepository;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class VacantFlatBillingTest {

    private final FlatMembershipRepository memberships = mock(FlatMembershipRepository.class);
    private final CanonicalBillingHelper helper = new CanonicalBillingHelper(memberships);

    private static CommunityFlat flat(long id, String number) {
        return CommunityFlat.builder().id(id).towerBlock("A").flatNumber(number)
                .udsSqft(new BigDecimal("900")).verificationStatus("VERIFIED").build();
    }

    private static AppUser user(long id) {
        AppUser user = mock(AppUser.class);
        when(user.getId()).thenReturn(id);
        return user;
    }

    @Test
    @DisplayName("an empty flat goes to its owner, an unowned one to the named account")
    void billsOwnerThenFallback() {
        CommunityFlat owned = flat(2, "102");
        AppUser owner = user(7);
        AppUser builder = user(1);
        when(memberships.findByCommunityIdWithFlatAndUser(5L)).thenReturn(List.of(
                FlatMembership.builder().flat(owned).user(owner).residentType("OWNER").build()));
        var occupied = List.of(new CanonicalBillingHelper.BillableUnit(user(3), "A-101", BigDecimal.TEN));
        var registered = List.of(flat(1, "101"), owned, flat(3, "103"));

        var withFallback = helper.resolveVacantUnits(5L, occupied, registered, builder);
        var without = helper.resolveVacantUnits(5L, occupied, registered, null);

        assertThat(withFallback.billable()).extracting(CanonicalBillingHelper.BillableUnit::flatLabel)
                .containsExactly("A-102", "A-103");
        assertThat(withFallback.billable()).extracting(CanonicalBillingHelper.BillableUnit::billedTo)
                .containsExactly(owner, builder);
        assertThat(without.unbilled()).containsExactly("A-103");
    }
}
