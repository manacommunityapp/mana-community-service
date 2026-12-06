package com.manacommunity.api.finance.requisition;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.finance.service.FinancePurchaseOrderService;
import com.manacommunity.api.governance.repository.CommunityBylawConfigRepository;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PurchaseRequisitionServiceTest {

    private final PurchaseRequisitionRepository requisitions = mock(PurchaseRequisitionRepository.class);
    private final PurchaseRequisitionService service = new PurchaseRequisitionService(requisitions,
            mock(CommunityBylawConfigRepository.class), mock(FinancePurchaseOrderService.class));

    private static AppUser user(long id, String role) {
        AppUser user = mock(AppUser.class);
        when(user.getId()).thenReturn(id);
        when(user.hasRole(role)).thenReturn(true);
        return user;
    }

    @Test
    @DisplayName("a large purchase needs three different approvers in order, none of them the requester")
    void threeLevels() {
        when(requisitions.save(any())).thenAnswer(call -> call.getArgument(0));
        AppUser requester = user(1, "ESTATE_MANAGER");
        PurchaseRequisition raised = service.raise(5L, requester, new PurchaseRequisitionService.Input("DG set", null, null,
                List.of(new PurchaseRequisitionService.ItemInput("Generator", 1, "no", new BigDecimal("300000")))));
        assertThat(raised.getLevelsRequired()).isEqualTo(3);
        when(requisitions.findByIdAndCommunityId(9L, 5L)).thenReturn(Optional.of(raised));

        assertThatThrownBy(() -> service.decide(5L, 9L, requester, true, null)).isInstanceOf(UnauthorizedActionException.class);
        assertThatThrownBy(() -> service.decide(5L, 9L, user(3, "TREASURER"), true, null))
                .isInstanceOf(UnauthorizedActionException.class);
        service.decide(5L, 9L, user(2, "ADMIN"), true, null);
        service.decide(5L, 9L, user(3, "TREASURER"), true, null);
        assertThat(raised.getStatus()).isEqualTo(PurchaseRequisition.Status.PENDING);
        assertThatThrownBy(() -> service.order(5L, 9L, new PurchaseRequisitionService.OrderInput(null, "V")))
                .isInstanceOf(InvalidInputException.class);
        service.decide(5L, 9L, user(4, "SECRETARY"), true, null);
        assertThat(raised.getStatus()).isEqualTo(PurchaseRequisition.Status.APPROVED);
    }

    @Test
    @DisplayName("the number of levels follows the amount")
    void levelsByAmount() {
        assertThat(service.levelsFor(5L, new BigDecimal("50000"))).isEqualTo(1);
        assertThat(service.levelsFor(5L, new BigDecimal("50001"))).isEqualTo(2);
        assertThat(service.levelsFor(5L, new BigDecimal("200001"))).isEqualTo(3);
    }
}
