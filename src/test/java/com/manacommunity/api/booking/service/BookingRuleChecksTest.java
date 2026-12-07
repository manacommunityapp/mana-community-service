package com.manacommunity.api.booking.service;

import com.manacommunity.api.booking.entity.BusinessRule;
import com.manacommunity.api.booking.entity.enums.RuleType;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BookingRuleChecksTest {

    final LocalDate today = LocalDate.of(2026, 12, 7);

    AppUser user(String flat, LocalDate born, String gender) {
        AppUser u = mock(AppUser.class);
        when(u.getFlatNo()).thenReturn(flat);
        when(u.getDateOfBirth()).thenReturn(born);
        when(u.getGender()).thenReturn(gender);
        return u;
    }

    BusinessRule rule(RuleType type, String value, String operator, String description) {
        return BusinessRule.builder().ruleType(type).ruleValue(value).ruleOperator(operator).description(description).build();
    }

    void check(BusinessRule rule, AppUser user, String from, String to, Integer guests) {
        BookingRuleChecks.check(List.of(rule), user, LocalTime.parse(from), LocalTime.parse(to), guests, today);
    }

    @Test
    void membersOnlyNeedsAFlat() {
        BusinessRule r = rule(RuleType.MEMBERS_ONLY, null, null, null);
        assertThatCode(() -> check(r, user("A-1", null, null), "10:00", "11:00", 0)).doesNotThrowAnyException();
        assertThatThrownBy(() -> check(r, user(" ", null, null), "10:00", "11:00", 0)).hasMessageContaining("flat");
    }

    @Test
    void guestRuleCanForbidOrCapGuests() {
        assertThatThrownBy(() -> check(rule(RuleType.GUESTS_ALLOWED, "false", null, null), user("A", null, null), "10:00", "11:00", 2))
                .hasMessageContaining("not allowed");
        check(rule(RuleType.GUESTS_ALLOWED, "false", null, null), user("A", null, null), "10:00", "11:00", null);
        assertThatThrownBy(() -> check(rule(RuleType.GUESTS_ALLOWED, "4", null, null), user("A", null, null), "10:00", "11:00", 5))
                .hasMessageContaining("At most 4");
        check(rule(RuleType.GUESTS_ALLOWED, "4", null, null), user("A", null, null), "10:00", "11:00", 4);
    }

    @Test
    void timeWindowKeepsTheWholeBookingInsideIt() {
        BusinessRule r = rule(RuleType.TIME_RESTRICTION, "06:00-22:00", null, null);
        check(r, user("A", null, null), "06:00", "22:00", 0);
        assertThatThrownBy(() -> check(r, user("A", null, null), "05:30", "07:00", 0)).hasMessageContaining("between");
        assertThatThrownBy(() -> check(r, user("A", null, null), "21:00", "22:30", 0)).hasMessageContaining("between");
        check(rule(RuleType.TIME_RESTRICTION, "nonsense", null, null), user("A", null, null), "03:00", "04:00", 0);
    }

    @Test
    void ageRuleIsAMinimumUnlessTheOperatorSaysMaximum() {
        BusinessRule min = rule(RuleType.AGE_RESTRICTION, "18", null, null);
        check(min, user("A", LocalDate.of(2000, 1, 1), null), "10:00", "11:00", 0);
        assertThatThrownBy(() -> check(min, user("A", LocalDate.of(2015, 1, 1), null), "10:00", "11:00", 0)).hasMessageContaining("18 and over");
        assertThatThrownBy(() -> check(min, user("A", null, null), "10:00", "11:00", 0)).hasMessageContaining("date of birth");
        BusinessRule max = rule(RuleType.AGE_RESTRICTION, "12", "<=", null);
        check(max, user("A", LocalDate.of(2018, 1, 1), null), "10:00", "11:00", 0);
        assertThatThrownBy(() -> check(max, user("A", LocalDate.of(2000, 1, 1), null), "10:00", "11:00", 0)).hasMessageContaining("up to 12");
    }

    @Test
    void genderRuleAndTheSocietysOwnWording() {
        BusinessRule r = rule(RuleType.GENDER_RESTRICTION, "FEMALE", null, "Ladies' hours only");
        check(r, user("A", null, "female"), "10:00", "11:00", 0);
        assertThatThrownBy(() -> check(r, user("A", null, "MALE"), "10:00", "11:00", 0)).hasMessage("Ladies' hours only");
    }

    @Test
    void weekdayAndWeekendRulesCloseTheAmenityOrCapTheHours() {
        LocalDate monday = LocalDate.of(2026, 12, 7);
        LocalDate saturday = LocalDate.of(2026, 12, 12);
        BusinessRule weekdayCap = rule(RuleType.WEEKDAY_RULE, "2", null, null);
        BusinessRule weekendClosed = rule(RuleType.WEEKEND_RULE, "closed", null, null);
        AppUser u = user("A", null, null);
        BookingRuleChecks.check(List.of(weekdayCap), u, LocalTime.of(10, 0), LocalTime.of(12, 0), 0, today, monday);
        assertThatThrownBy(() -> BookingRuleChecks.check(List.of(weekdayCap), u, LocalTime.of(10, 0), LocalTime.of(13, 0), 0, today, monday))
                .hasMessageContaining("limited to 2 hours");
        // the weekday cap does not apply on a Saturday, but a weekend closure does
        BookingRuleChecks.check(List.of(weekdayCap), u, LocalTime.of(10, 0), LocalTime.of(16, 0), 0, today, saturday);
        assertThatThrownBy(() -> BookingRuleChecks.check(List.of(weekendClosed), u, LocalTime.of(10, 0), LocalTime.of(11, 0), 0, today, saturday))
                .hasMessageContaining("closed on weekends");
        BookingRuleChecks.check(List.of(weekendClosed), u, LocalTime.of(10, 0), LocalTime.of(11, 0), 0, today, monday);
    }
}
