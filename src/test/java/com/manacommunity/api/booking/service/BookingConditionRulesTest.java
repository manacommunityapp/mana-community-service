package com.manacommunity.api.booking.service;

import com.manacommunity.api.booking.entity.BusinessRule;
import com.manacommunity.api.booking.entity.enums.RuleType;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Festival, repeat booking, deposit and approval rules. */
class BookingConditionRulesTest {

    private static final LocalDate DIWALI = LocalDate.of(2026, 11, 8);
    private static final LocalDate TODAY = LocalDate.of(2026, 10, 1);

    private static BusinessRule rule(RuleType type, String value) {
        return BusinessRule.builder().ruleType(type).ruleValue(value).build();
    }

    private static BusinessRule festival(String value) {
        BusinessRule rule = rule(RuleType.FESTIVAL_RULE, value);
        rule.setValidFrom(DIWALI.minusDays(1));
        rule.setValidTo(DIWALI.plusDays(1));
        return rule;
    }

    private static void book(BusinessRule rule, LocalDate date, int hours) {
        BookingRuleChecks.check(List.of(rule), new AppUser(), LocalTime.of(10, 0), LocalTime.of(10 + hours, 0), 0,
                TODAY, date);
    }

    @Test
    void anAmenityCanCloseForAFestival() {
        assertThatThrownBy(() -> book(festival("closed"), DIWALI, 1)).hasMessageContaining("closed on festival days");
        assertThatCode(() -> book(festival("closed"), DIWALI.plusDays(2), 1)).doesNotThrowAnyException();
    }

    @Test
    void festivalBookingsCanBeShortened() {
        assertThatThrownBy(() -> book(festival("2"), DIWALI, 3)).hasMessageContaining("limited to 2 hours");
        assertThatCode(() -> book(festival("2"), DIWALI, 2)).doesNotThrowAnyException();
    }

    @Test
    void aFestivalRuleWithoutDatesDoesNothing() {
        assertThatCode(() -> book(rule(RuleType.FESTIVAL_RULE, "closed"), DIWALI, 1)).doesNotThrowAnyException();
    }

    @Test
    void repeatBookingsCanBeStoppedOrCapped() {
        assertThatThrownBy(() -> BookingRuleChecks.checkRepeat(List.of(rule(RuleType.RECURRING_RULE, "closed")), 2, TODAY))
                .hasMessageContaining("not allowed");
        assertThatThrownBy(() -> BookingRuleChecks.checkRepeat(List.of(rule(RuleType.RECURRING_RULE, "4")), 5, TODAY))
                .hasMessageContaining("at most 4");
        assertThatCode(() -> BookingRuleChecks.checkRepeat(List.of(rule(RuleType.RECURRING_RULE, "4")), 4, TODAY))
                .doesNotThrowAnyException();
    }

    @Test
    void anApprovalRuleHoldsTheBooking() {
        assertThat(BookingRuleChecks.conditions(List.of(rule(RuleType.COMMITTEE_APPROVAL, "true")), TODAY).needsApproval())
                .isTrue();
        assertThat(BookingRuleChecks.conditions(List.of(rule(RuleType.SECURITY_APPROVAL, "false")), TODAY).needsApproval())
                .isFalse();
    }

    @Test
    void aDepositRuleRecordsTheAmountAndHoldsTheBooking() {
        BookingRuleChecks.Conditions conditions =
                BookingRuleChecks.conditions(List.of(rule(RuleType.DEPOSIT_REQUIRED, "5,000")), TODAY);

        assertThat(conditions.deposit()).isEqualByComparingTo("5000");
        assertThat(conditions.needsApproval()).isTrue();
    }

    @Test
    void rulesOutsideTheirDatesDoNotApply() {
        BusinessRule seasonal = rule(RuleType.DEPOSIT_REQUIRED, "5000");
        seasonal.setValidFrom(DIWALI);

        assertThat(BookingRuleChecks.conditions(List.of(seasonal), DIWALI.minusDays(1)).needsApproval()).isFalse();
    }

    @Test
    void anAmountThatCannotBeReadAsksForNothing() {
        assertThat(BookingRuleChecks.conditions(List.of(rule(RuleType.DEPOSIT_REQUIRED, "yes")), TODAY).needsApproval())
                .isFalse();
    }
}
