package com.manacommunity.api.finance.discount;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.finance.office.FinanceOffice;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class ScheduledDiscountService {

    private final ScheduledDiscountRepository discounts;

    public record Input(String billingMonth, String discountType, BigDecimal discountValue, String reason) {
    }

    @Transactional(readOnly = true)
    public List<ScheduledDiscount> list(AppUser office) {
        return discounts.findByCommunityIdOrderByBillingMonthDescIdDesc(FinanceOffice.require(office));
    }

    @Transactional
    public ScheduledDiscount add(AppUser office, Input in) {
        Long communityId = FinanceOffice.require(office);
        YearMonth month;
        try {
            month = YearMonth.parse(in.billingMonth() == null ? "" : in.billingMonth().trim());
        } catch (DateTimeParseException e) {
            throw new InvalidInputException("Choose the month the discount is for.");
        }
        if (month.isBefore(YearMonth.now())) {
            throw new InvalidInputException("A discount can only be set for this month or a later one.");
        }
        String type = in.discountType() == null ? "" : in.discountType().trim().toUpperCase(Locale.ROOT);
        if (!type.equals("FIXED") && !type.equals("PERCENT")) {
            throw new InvalidInputException("The discount must be an amount (FIXED) or a percentage (PERCENT).");
        }
        BigDecimal value = in.discountValue();
        if (value == null || value.signum() <= 0 || value.stripTrailingZeros().scale() > 2) {
            throw new InvalidInputException("Give a discount above zero, in rupees and paise.");
        }
        if (type.equals("PERCENT") && value.compareTo(new BigDecimal("100")) > 0) {
            throw new InvalidInputException("A percentage discount cannot be more than 100.");
        }
        String reason = in.reason() == null ? "" : in.reason().trim();
        if (reason.isEmpty() || reason.length() > 200) {
            throw new InvalidInputException("Say what the discount is for, in 200 characters or fewer.");
        }
        return discounts.save(ScheduledDiscount.builder()
                .communityId(communityId).billingMonth(month.toString()).discountType(type).discountValue(value)
                .reason(reason).createdBy(office.getId()).createdAt(LocalDateTime.now()).build());
    }

    /** Stops a discount applying to bills not yet raised. Bills already raised keep it. */
    @Transactional
    public ScheduledDiscount cancel(AppUser office, Long id) {
        Long communityId = FinanceOffice.require(office);
        ScheduledDiscount row = discounts.findById(id)
                .filter(d -> communityId.equals(d.getCommunityId()))
                .orElseThrow(() -> new ResourceNotFoundException("Discount", id));
        row.setCancelled(true);
        return discounts.save(row);
    }

    @Transactional(readOnly = true)
    public List<ScheduledDiscount> forMonth(Long communityId, YearMonth month) {
        return discounts.findByCommunityIdAndBillingMonthAndCancelledFalse(communityId, month.toString());
    }

    /** What the discounts take off one maintenance charge; never more than the charge itself. */
    public static BigDecimal amountOff(List<ScheduledDiscount> list, BigDecimal maintenance) {
        BigDecimal off = BigDecimal.ZERO;
        for (ScheduledDiscount d : list) {
            off = off.add("PERCENT".equals(d.getDiscountType())
                    ? maintenance.multiply(d.getDiscountValue()).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP)
                    : d.getDiscountValue());
        }
        return off.min(maintenance).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }
}
