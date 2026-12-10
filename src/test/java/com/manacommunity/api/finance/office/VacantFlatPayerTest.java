package com.manacommunity.api.finance.office;

import com.manacommunity.api.finance.service.CanonicalBillingHelper;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.BillingRunLineItemRepository;
import com.manacommunity.api.repository.BillingRunRepository;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.resident.repository.CommunityFlatRepository;
import com.manacommunity.api.service.IdempotentBillingService;
import com.manacommunity.api.service.LedgerService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Who is billed for a registered flat with no owner. */
class VacantFlatPayerTest {

    private final AppUserRepository users = mock(AppUserRepository.class);
    private final CanonicalBillingHelper helper = mock(CanonicalBillingHelper.class);
    private final CommunityBillingSettingsRepository settings = mock(CommunityBillingSettingsRepository.class);
    private final IdempotentBillingService billing = new IdempotentBillingService(mock(BillingRunRepository.class),
            mock(BillingRunLineItemRepository.class), mock(InvoiceRepository.class), users,
            mock(CommunityRepository.class), mock(LedgerService.class));

    private final AppUser builder = account(1L, 7L);

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(billing, "canonicalBillingHelper", helper);
        ReflectionTestUtils.setField(billing, "flatRepo", mock(CommunityFlatRepository.class));
        ReflectionTestUtils.setField(billing, "billingSettings", settings);
        when(helper.resolveVacantUnits(any(), any(), any(), any()))
                .thenReturn(new CanonicalBillingHelper.VacantUnits(List.of(), List.of()));
        when(settings.findById(7L)).thenReturn(Optional.of(
                CommunityBillingSettings.builder().communityId(7L).vacantFlatsPayerEmail("builder@example.test").build()));
        when(users.findByEmailIgnoreCase("builder@example.test")).thenReturn(Optional.of(builder));
    }

    @Test
    void theSocietysChosenAccountPaysWhenNoneIsNamedForTheRun() {
        billing.unbilledFlats(7L, new IdempotentBillingService.VacantFlats(true, null));

        verify(helper).resolveVacantUnits(eq(7L), any(), any(), eq(builder));
    }

    @Test
    void itIsNotUsedWhenVacantFlatsAreLeftOut() {
        billing.unbilledFlats(7L, IdempotentBillingService.VacantFlats.SKIP);

        verify(helper).resolveVacantUnits(eq(7L), any(), any(), isNull());
    }

    @Test
    void anAccountThatHasMovedToAnotherSocietyIsNotBilled() {
        when(users.findByEmailIgnoreCase("builder@example.test")).thenReturn(Optional.of(account(1L, 8L)));

        billing.unbilledFlats(7L, new IdempotentBillingService.VacantFlats(true, null));

        verify(helper).resolveVacantUnits(eq(7L), any(), any(), isNull());
    }

    private static AppUser account(long id, long societyId) {
        AppUser user = new AppUser();
        user.setId(id);
        Community society = new Community();
        society.setId(societyId);
        user.setCommunity(society);
        return user;
    }
}
