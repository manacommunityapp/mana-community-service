package com.manacommunity.api.finance.gst;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.finance.office.FinanceOffice;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class GstRateService {

    private static final BigDecimal HIGHEST_RATE = new BigDecimal("40");

    private final GstRateRepository rates;

    public record Input(LocalDate effectiveFrom, BigDecimal exemptionLimit, BigDecimal maintenanceRate,
                        BigDecimal sinkingFundRate, BigDecimal parkingRate, BigDecimal waterRate,
                        BigDecimal otherRate, BigDecimal penaltyRate) {
    }

    /** The rates in force on a date: the latest set that has started, otherwise the standard ones. */
    @Transactional(readOnly = true)
    public LineGst.Rates ratesOn(Long communityId, LocalDate date) {
        return rates.findFirstByCommunityIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(communityId, date)
                .map(GstRateService::toRates)
                .orElseGet(LineGst.Rates::standard);
    }

    @Transactional(readOnly = true)
    public List<GstRate> list(AppUser office) {
        return rates.findByCommunityIdOrderByEffectiveFromDesc(FinanceOffice.require(office));
    }

    /** Adds the set starting on a date, or replaces it if there is already one for that date. */
    @Transactional
    public GstRate save(AppUser office, Input in) {
        Long communityId = FinanceOffice.require(office);
        if (in.effectiveFrom() == null) {
            throw new InvalidInputException("Choose the date these rates start from.");
        }
        BigDecimal limit = in.exemptionLimit() == null ? BigDecimal.ZERO : in.exemptionLimit();
        if (limit.signum() < 0 || limit.compareTo(new BigDecimal("10000000")) > 0) {
            throw new InvalidInputException("The exemption limit must be between 0 and 1 crore.");
        }
        GstRate row = rates.findByCommunityIdAndEffectiveFrom(communityId, in.effectiveFrom())
                .orElseGet(() -> GstRate.builder().communityId(communityId).effectiveFrom(in.effectiveFrom()).build());
        row.setExemptionLimit(limit);
        row.setMaintenanceRate(rate(in.maintenanceRate(), "Maintenance"));
        row.setSinkingFundRate(rate(in.sinkingFundRate(), "Sinking fund"));
        row.setParkingRate(rate(in.parkingRate(), "Parking"));
        row.setWaterRate(rate(in.waterRate(), "Water"));
        row.setOtherRate(rate(in.otherRate(), "Other charges"));
        row.setPenaltyRate(rate(in.penaltyRate(), "Late payment penalty"));
        row.setUpdatedBy(office.getId());
        row.setUpdatedAt(LocalDateTime.now());
        return rates.save(row);
    }

    @Transactional
    public void delete(AppUser office, Long id) {
        Long communityId = FinanceOffice.require(office);
        GstRate row = rates.findById(id)
                .filter(r -> communityId.equals(r.getCommunityId()))
                .orElseThrow(() -> new ResourceNotFoundException("GST rate", id));
        rates.delete(row);
    }

    static LineGst.Rates toRates(GstRate r) {
        Map<LineGst.Charge, BigDecimal> percent = new EnumMap<>(LineGst.Charge.class);
        percent.put(LineGst.Charge.MAINTENANCE, r.getMaintenanceRate());
        percent.put(LineGst.Charge.SINKING_FUND, r.getSinkingFundRate());
        percent.put(LineGst.Charge.PARKING, r.getParkingRate());
        percent.put(LineGst.Charge.WATER, r.getWaterRate());
        percent.put(LineGst.Charge.OTHER, r.getOtherRate());
        percent.put(LineGst.Charge.PENALTY, r.getPenaltyRate());
        return new LineGst.Rates(r.getExemptionLimit(), percent);
    }

    private static BigDecimal rate(BigDecimal value, String what) {
        if (value == null) return BigDecimal.ZERO;
        if (value.signum() < 0 || value.compareTo(HIGHEST_RATE) > 0 || value.stripTrailingZeros().scale() > 2) {
            throw new InvalidInputException(what + " GST must be between 0 and 40 per cent.");
        }
        return value;
    }
}
