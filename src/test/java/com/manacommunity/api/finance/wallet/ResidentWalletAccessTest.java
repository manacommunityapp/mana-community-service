package com.manacommunity.api.finance.wallet;

import com.manacommunity.api.cfbos.wallet.controller.WalletController;
import com.manacommunity.api.cfbos.wallet.dto.TopupWalletRequest;
import com.manacommunity.api.cfbos.wallet.entity.SecurityDeposit;
import com.manacommunity.api.cfbos.wallet.enums.DepositStatus;
import com.manacommunity.api.cfbos.wallet.service.WalletService;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.security.CommunityMembershipService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Finance staff reach only their own society's wallets and deposits.
 * (Kept outside a "cfbos" folder because the build skips tests found in one.)
 */
class ResidentWalletAccessTest {

    private static final long SOCIETY = 7L;
    private static final long OTHER_SOCIETY = 8L;

    private final WalletService wallets = mock(WalletService.class);
    private final LoggedInUserService loggedIn = mock(LoggedInUserService.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final CommunityMembershipService membership = mock(CommunityMembershipService.class);
    private final WalletController controller = new WalletController(wallets, loggedIn, users, membership);

    private final AppUser neighbour = user(10L, "RESIDENT", SOCIETY);
    private final AppUser stranger = user(11L, "RESIDENT", OTHER_SOCIETY);

    @BeforeEach
    void setUp() {
        when(loggedIn.resolve(any())).thenReturn(user(1L, "ADMIN", SOCIETY));
        when(users.findById(10L)).thenReturn(Optional.of(neighbour));
        when(users.findById(11L)).thenReturn(Optional.of(stranger));
    }

    @Test
    void staffSeeAResidentOfTheirOwnSociety() {
        controller.getWallet(10L, null);

        verify(wallets).getWallet(10L);
    }

    @Test
    void anotherSocietysResidentCannotBeReadOrChanged() {
        TopupWalletRequest topup = new TopupWalletRequest();
        topup.setResidentId(11L);
        topup.setAmount(new BigDecimal("500"));

        assertThatThrownBy(() -> controller.getWallet(11L, null)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> controller.getPassbook(11L, null)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> controller.getDeposits(11L, null)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> controller.topup(topup, null)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> controller.createDeposit(deposit(11L, "500"), null))
                .isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(wallets);
    }

    @Test
    void aRequestNamingNobodyIsRefused() {
        assertThatThrownBy(() -> controller.topup(new TopupWalletRequest(), null))
                .isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(wallets);
    }

    @Test
    void someoneWhoAlsoHasAHomeHereCanBeReached() {
        when(membership.isUserAuthorizedForCommunity(11L, SOCIETY)).thenReturn(true);

        assertThatCode(() -> controller.getWallet(11L, null)).doesNotThrowAnyException();
    }

    @Test
    void aPlatformAdministratorsWalletIsNotOpenToEverySociety() {
        stranger.setRole("SUPER_ADMIN");
        when(membership.isUserAuthorizedForCommunity(11L, SOCIETY)).thenReturn(true);

        assertThatThrownBy(() -> controller.getWallet(11L, null)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void aNewDepositCannotOverwriteAnExistingOne() {
        SecurityDeposit sent = deposit(10L, "5000");
        sent.setId(999L);
        sent.setStatus(DepositStatus.REFUNDED);
        sent.setJournalEntryId(42L);

        controller.createDeposit(sent, null);

        ArgumentCaptor<SecurityDeposit> saved = ArgumentCaptor.forClass(SecurityDeposit.class);
        verify(wallets).saveSecurityDeposit(saved.capture());
        assertThat(saved.getValue().getId()).isNull();
        assertThat(saved.getValue().getStatus()).isEqualTo(DepositStatus.HELD);
        assertThat(saved.getValue().getJournalEntryId()).isNull();
        assertThat(saved.getValue().getCreatedBy()).isEqualTo(1L);
    }

    @Test
    void aDepositMustBeMoreThanZero() {
        assertThatThrownBy(() -> controller.createDeposit(deposit(10L, "0"), null))
                .isInstanceOf(InvalidInputException.class);
    }

    private static SecurityDeposit deposit(long residentId, String amount) {
        return SecurityDeposit.builder().residentId(residentId).propertyId(3L).depositType("SECURITY")
                .amount(new BigDecimal(amount)).depositDate(LocalDate.of(2026, 12, 10)).build();
    }

    private static AppUser user(long id, String role, long societyId) {
        AppUser user = new AppUser();
        user.setId(id);
        user.setRole(role);
        Community society = new Community();
        society.setId(societyId);
        user.setCommunity(society);
        return user;
    }
}
