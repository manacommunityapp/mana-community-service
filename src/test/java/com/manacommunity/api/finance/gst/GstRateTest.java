package com.manacommunity.api.finance.gst;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

import static com.manacommunity.api.finance.gst.LineGst.Charge.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GstRateTest {

    private static BigDecimal rs(String value) {
        return new BigDecimal(value);
    }

    private static LineGst.Rates rates(String limit, Map<LineGst.Charge, String> percent) {
        Map<LineGst.Charge, BigDecimal> m = new EnumMap<>(LineGst.Charge.class);
        percent.forEach((k, v) -> m.put(k, rs(v)));
        return new LineGst.Rates(rs(limit), m);
    }

    @Test
    @DisplayName("standard rates: 18% above ₹7,500, water left out")
    void standardMatchesTheOldRule() {
        LineGst.Result under = LineGst.compute(Map.of(MAINTENANCE, rs("7500"), WATER, rs("900")), LineGst.Rates.standard());
        assertThat(under.total()).isEqualByComparingTo("0");

        LineGst.Result over = LineGst.compute(
                Map.of(MAINTENANCE, rs("7000"), SINKING_FUND, rs("501"), WATER, rs("900")), LineGst.Rates.standard());
        assertThat(over.cgst()).isEqualByComparingTo("675.09");
        assertThat(over.sgst()).isEqualByComparingTo("675.09");
    }

    @Test
    @DisplayName("each line is taxed at its own rate, and a rate of zero takes it out of the limit too")
    void eachLineHasItsOwnRate() {
        LineGst.Rates own = rates("1000", Map.of(MAINTENANCE, "18", PARKING, "5", SINKING_FUND, "0"));

        LineGst.Result result = LineGst.compute(
                Map.of(MAINTENANCE, rs("2000"), PARKING, rs("400"), SINKING_FUND, rs("5000")), own);

        // 2000 at 9% + 400 at 2.5%
        assertThat(result.cgst()).isEqualByComparingTo("190.00");
        assertThat(result.total()).isEqualByComparingTo("380.00");

        assertThat(LineGst.compute(Map.of(MAINTENANCE, rs("900"), SINKING_FUND, rs("5000")), own).total())
                .isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("an exemption limit of zero taxes every bill")
    void noExemption() {
        assertThat(LineGst.compute(Map.of(MAINTENANCE, rs("100")), rates("0", Map.of(MAINTENANCE, "18"))).total())
                .isEqualByComparingTo("18.00");
    }

    private static AppUser office(String role) {
        Community community = new Community();
        community.setId(7L);
        AppUser user = new AppUser();
        user.setId(1L);
        user.setRole(role);
        user.setCommunity(community);
        return user;
    }

    private static GstRateService.Input input(String rate) {
        return new GstRateService.Input(LocalDate.of(2027, 4, 1), rs("7500"), rs(rate), rs("18"), rs("18"),
                rs("0"), rs("18"), rs("0"));
    }

    @Test
    @DisplayName("only the finance office sets rates, within sensible bounds, for its own society")
    void savingIsGuarded() {
        GstRateRepository repository = mock(GstRateRepository.class);
        when(repository.save(any())).thenAnswer(call -> call.getArgument(0));
        GstRateService service = new GstRateService(repository);

        assertThat(service.save(office("TREASURER"), input("12")).getCommunityId()).isEqualTo(7L);
        assertThatThrownBy(() -> service.save(office("RESIDENT"), input("12")))
                .isInstanceOf(UnauthorizedActionException.class);
        assertThatThrownBy(() -> service.save(office("TREASURER"), input("41")))
                .isInstanceOf(InvalidInputException.class);

        when(repository.findById(3L)).thenReturn(Optional.of(GstRate.builder().id(3L).communityId(8L).build()));
        assertThatThrownBy(() -> service.delete(office("TREASURER"), 3L)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("until a society saves rates, the standard ones apply")
    void fallsBackToStandard() {
        GstRateRepository repository = mock(GstRateRepository.class);
        LocalDate date = LocalDate.of(2027, 1, 1);
        when(repository.findFirstByCommunityIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(7L, date))
                .thenReturn(Optional.empty());

        assertThat(new GstRateService(repository).ratesOn(7L, date)).isEqualTo(LineGst.Rates.standard());
    }
}
