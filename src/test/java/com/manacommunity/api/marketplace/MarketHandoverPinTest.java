package com.manacommunity.api.marketplace;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.marketplace.dto.MarketHandoverPassDto;
import com.manacommunity.api.marketplace.entity.MarketHandoverPass;
import com.manacommunity.api.marketplace.entity.MarketOrder;
import com.manacommunity.api.marketplace.repository.MarketHandoverPassRepository;
import com.manacommunity.api.marketplace.repository.MarketOrderRepository;
import com.manacommunity.api.marketplace.service.MarketHandoverSecurityService;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MarketHandoverPinTest {

    private final MarketHandoverPassRepository passes = mock(MarketHandoverPassRepository.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final MarketHandoverSecurityService service =
            new MarketHandoverSecurityService(passes, mock(MarketOrderRepository.class), encoder);

    private static AppUser user(long id) {
        AppUser u = mock(AppUser.class);
        when(u.getId()).thenReturn(id);
        return u;
    }

    private MarketHandoverPass passFor(MarketOrder.OrderStatus status, MarketHandoverPass.PassStatus passStatus) {
        MarketOrder order = MarketOrder.builder().id(7L).buyer(user(10L)).status(status).build();
        MarketHandoverPass pass = MarketHandoverPass.builder().id(1L).order(order).passQrCode("GATE-PASS-X")
                .otpPinHash("old-hash").status(passStatus).expiresAt(LocalDateTime.now().minusHours(1)).build();
        when(passes.findByOrderId(7L)).thenReturn(Optional.of(pass));
        when(passes.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(encoder.encode(any())).thenAnswer(inv -> "hash:" + inv.getArgument(0));
        return pass;
    }

    @Test
    @DisplayName("the buyer gets a fresh 4-digit PIN; only its hash is stored and the old PIN stops working")
    void buyerGetsFreshPin() {
        MarketHandoverPass pass = passFor(MarketOrder.OrderStatus.CONFIRMED, MarketHandoverPass.PassStatus.EXPIRED);

        MarketHandoverPassDto dto = service.issuePinToBuyer(7L, user(10L));

        assertThat(dto.getOtpPin()).matches("[1-9][0-9]{3}");
        assertThat(pass.getOtpPinHash()).isEqualTo("hash:" + dto.getOtpPin());
        assertThat(pass.getStatus()).isEqualTo(MarketHandoverPass.PassStatus.ACTIVE);
        assertThat(pass.getExpiresAt()).isAfter(LocalDateTime.now().plusHours(47));
    }

    @Test
    @DisplayName("nobody but the buyer can get the PIN, not even the seller")
    void onlyTheBuyer() {
        passFor(MarketOrder.OrderStatus.CONFIRMED, MarketHandoverPass.PassStatus.ACTIVE);
        assertThatThrownBy(() -> service.issuePinToBuyer(7L, user(20L))).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("there is no PIN to issue once the order is handed over or closed")
    void nothingToIssueWhenClosed() {
        passFor(MarketOrder.OrderStatus.DELIVERED, MarketHandoverPass.PassStatus.VERIFIED);
        assertThatThrownBy(() -> service.issuePinToBuyer(7L, user(10L))).isInstanceOf(InvalidInputException.class);
        passFor(MarketOrder.OrderStatus.CANCELLED, MarketHandoverPass.PassStatus.ACTIVE);
        assertThatThrownBy(() -> service.issuePinToBuyer(7L, user(10L))).isInstanceOf(InvalidInputException.class);
    }
}
