package com.manacommunity.api.payments;

import com.manacommunity.api.cfbos.wallet.engine.WalletEngine;
import com.manacommunity.api.cfbos.wallet.entity.ManaPayTopup;
import com.manacommunity.api.cfbos.wallet.enums.WalletTransactionType;
import com.manacommunity.api.cfbos.wallet.repository.CfbosWalletTransactionRepository;
import com.manacommunity.api.cfbos.wallet.repository.ManaPayTopupRepository;
import com.manacommunity.api.cfbos.wallet.service.ManaPayTopupService;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Residents add money to their own Mana Pay wallet; it is credited once, only after payment. */
class ManaPayTopupServiceTest {

    private final ManaPayTopupRepository topups = mock(ManaPayTopupRepository.class);
    private final WalletEngine wallet = mock(WalletEngine.class);
    private final ManaPayTopupService service =
            new ManaPayTopupService(topups, wallet, mock(CfbosWalletTransactionRepository.class));
    private AppUser resident;

    @BeforeEach
    void setUp() {
        Community c = new Community();
        c.setId(7L);
        resident = new AppUser();
        resident.setId(101L);
        resident.setCommunity(c);
        when(topups.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void aTopUpIsCreatedPendingForTheResidentsOwnSociety() {
        ManaPayTopup t = service.create(resident, new BigDecimal("500"));
        assertThat(t.getStatus()).isEqualTo(ManaPayTopup.Status.PENDING);
        assertThat(t.getUserId()).isEqualTo(101L);
        assertThat(t.getCommunityId()).isEqualTo(7L);
        assertThat(t.getAmount()).isEqualByComparingTo("500.00");
        verifyNoInteractions(wallet); // nothing is credited before payment
    }

    @Test
    void amountsOutsideTheLimitsAreRefused() {
        assertThatThrownBy(() -> service.create(resident, new BigDecimal("5"))).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> service.create(resident, new BigDecimal("10000.01"))).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> service.create(resident, null)).isInstanceOf(InvalidInputException.class);
    }

    @Test
    void someoneWithoutASocietyCannotTopUp() {
        resident.setCommunity(null);
        assertThatThrownBy(() -> service.create(resident, new BigDecimal("100"))).isInstanceOf(InvalidInputException.class);
    }

    @Test
    void aConfirmedPaymentCreditsTheWalletOnce() {
        ManaPayTopup t = ManaPayTopup.builder().id(9L).userId(101L).communityId(7L).amount(new BigDecimal("500.00")).build();
        when(topups.findByIdForUpdate(9L)).thenReturn(Optional.of(t));

        service.credit(9L, 77L, "CF-PAY-1");
        service.credit(9L, 77L, "CF-PAY-1"); // the gateway confirms again

        verify(wallet, times(1)).creditWallet(eq(101L), eq(new BigDecimal("500.00")), eq(WalletTransactionType.TOPUP),
                eq("MANA_PAY_TOPUP"), eq(9L), contains("CF-PAY-1"));
        assertThat(t.getStatus()).isEqualTo(ManaPayTopup.Status.CREDITED);
        assertThat(t.getPaymentOrderId()).isEqualTo(77L);
    }

    @Test
    void anUnknownTopUpCreditsNothing() {
        when(topups.findByIdForUpdate(404L)).thenReturn(Optional.empty());
        service.credit(404L, 1L, "x");
        verifyNoInteractions(wallet);
    }
}
