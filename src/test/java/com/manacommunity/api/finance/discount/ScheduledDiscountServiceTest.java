package com.manacommunity.api.finance.discount;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ScheduledDiscountServiceTest {

    private static ScheduledDiscount discount(String type, String value) {
        return ScheduledDiscount.builder().discountType(type).discountValue(new BigDecimal(value)).build();
    }

    @Test
    @DisplayName("discounts add up but never take off more than the charge")
    void amountOff() {
        BigDecimal charge = new BigDecimal("2000.00");

        assertThat(ScheduledDiscountService.amountOff(List.of(), charge)).isEqualByComparingTo("0");
        assertThat(ScheduledDiscountService.amountOff(
                List.of(discount("PERCENT", "10"), discount("FIXED", "150")), charge)).isEqualByComparingTo("350.00");
        assertThat(ScheduledDiscountService.amountOff(List.of(discount("FIXED", "5000")), charge))
                .isEqualByComparingTo("2000.00");
    }

    @Test
    @DisplayName("only the finance office sets one, for a month that has not passed")
    void adding() {
        ScheduledDiscountRepository repository = mock(ScheduledDiscountRepository.class);
        when(repository.save(any())).thenAnswer(call -> call.getArgument(0));
        ScheduledDiscountService service = new ScheduledDiscountService(repository);
        Community community = new Community();
        community.setId(7L);
        AppUser treasurer = new AppUser();
        treasurer.setRole("TREASURER");
        treasurer.setCommunity(community);

        String next = YearMonth.now().plusMonths(1).toString();
        assertThat(service.add(treasurer, new ScheduledDiscountService.Input(next, "percent", new BigDecimal("5"), "Early year"))
                .getDiscountType()).isEqualTo("PERCENT");

        String past = YearMonth.now().minusMonths(1).toString();
        assertThatThrownBy(() -> service.add(treasurer,
                new ScheduledDiscountService.Input(past, "FIXED", BigDecimal.TEN, "Late")))
                .isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> service.add(treasurer,
                new ScheduledDiscountService.Input(next, "PERCENT", new BigDecimal("101"), "Too much")))
                .isInstanceOf(InvalidInputException.class);

        treasurer.setRole("RESIDENT");
        assertThatThrownBy(() -> service.add(treasurer,
                new ScheduledDiscountService.Input(next, "FIXED", BigDecimal.TEN, "No")))
                .isInstanceOf(UnauthorizedActionException.class);
    }
}
