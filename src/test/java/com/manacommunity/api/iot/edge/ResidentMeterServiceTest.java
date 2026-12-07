package com.manacommunity.api.iot.edge;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.finance.wallet.service.CommunityWalletService;
import com.manacommunity.api.iot.edge.entity.PrepaidMeterAccount;
import com.manacommunity.api.iot.edge.repository.PrepaidMeterAccountRepository;
import com.manacommunity.api.iot.edge.service.PrepaidMeterDeductionService;
import com.manacommunity.api.iot.edge.service.ResidentMeterService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ResidentMeterServiceTest {

    PrepaidMeterAccountRepository meters = mock(PrepaidMeterAccountRepository.class);
    PrepaidMeterDeductionService deductions = mock(PrepaidMeterDeductionService.class);
    CommunityWalletService wallet = mock(CommunityWalletService.class);
    ResidentMeterService service = new ResidentMeterService(meters, deductions, wallet);
    AppUser resident;
    PrepaidMeterAccount mine;
    PrepaidMeterAccount neighbours;

    @BeforeEach
    void setUp() {
        resident = mock(AppUser.class);
        when(resident.getId()).thenReturn(20L);
        when(resident.getFlatNo()).thenReturn("A-1");
        when(resident.getCommunity()).thenReturn(Community.builder().id(5L).build());
        mine = PrepaidMeterAccount.builder().meterId(100L).communityId(5L).unitNumber("a-1").balance(new BigDecimal("80"))
                .lowBalanceThreshold(new BigDecimal("100")).ratePerUnit(new BigDecimal("8")).totalConsumed(new BigDecimal("12")).active(true).build();
        neighbours = PrepaidMeterAccount.builder().meterId(101L).communityId(5L).unitNumber("B-2").balance(new BigDecimal("500"))
                .lowBalanceThreshold(new BigDecimal("100")).ratePerUnit(new BigDecimal("8")).totalConsumed(BigDecimal.ZERO).active(true).build();
        when(meters.findByCommunityId(5L)).thenReturn(List.of(mine, neighbours));
        when(wallet.getBalance(20L, 5L)).thenReturn(new BigDecimal("1000"));
    }

    @Test
    void aResidentSeesOnlyTheirOwnFlatsMeter_andIsToldWhenItIsLow() {
        List<ResidentMeterService.MeterView> views = service.mine(resident);
        assertThat(views).hasSize(1);
        assertThat(views.get(0).meterId()).isEqualTo(100L);
        assertThat(views.get(0).lowBalance()).isTrue();
        assertThat(views.get(0).walletBalance()).isEqualByComparingTo("1000");
    }

    @Test
    void aTopUpMovesMoneyFromTheWalletToTheMeter() {
        when(meters.findByMeterIdForUpdate(100L)).thenReturn(Optional.of(mine));
        PrepaidMeterAccount after = PrepaidMeterAccount.builder().meterId(100L).communityId(5L).unitNumber("a-1")
                .balance(new BigDecimal("380")).lowBalanceThreshold(new BigDecimal("100")).ratePerUnit(new BigDecimal("8"))
                .totalConsumed(new BigDecimal("12")).active(true).build();
        when(deductions.rechargeAccount(100L, new BigDecimal("300"))).thenReturn(after);

        ResidentMeterService.MeterView view = service.rechargeFromWallet(resident, 100L, new BigDecimal("300"));

        verify(wallet).payMeterRecharge(20L, 5L, 100L, new BigDecimal("300"));
        assertThat(view.balance()).isEqualByComparingTo("380");
        assertThat(view.lowBalance()).isFalse();
    }

    @Test
    void aNeighboursMeterAndBadAmountsAreRefusedBeforeAnyMoneyMoves() {
        when(meters.findByMeterIdForUpdate(101L)).thenReturn(Optional.of(neighbours));
        assertThatThrownBy(() -> service.rechargeFromWallet(resident, 101L, new BigDecimal("100"))).isInstanceOf(UnauthorizedActionException.class);
        assertThatThrownBy(() -> service.rechargeFromWallet(resident, 100L, BigDecimal.ZERO)).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> service.rechargeFromWallet(resident, 100L, new BigDecimal("50001"))).isInstanceOf(InvalidInputException.class);
        verify(wallet, never()).payMeterRecharge(org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.any());
    }
}
