package com.manacommunity.api.finance.gst;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/**
 * GST on a bill, worked out line by line. Each charge has its own rate (0 means no GST on that line). If the
 * taxable lines together come to no more than the exemption limit, the bill carries no GST at all.
 */
public final class LineGst {

    /** The kinds of charge a maintenance bill can carry. */
    public enum Charge { MAINTENANCE, SINKING_FUND, PARKING, WATER, OTHER, PENALTY }

    private LineGst() {
    }

    public record Rates(BigDecimal exemptionLimit, Map<Charge, BigDecimal> percent) {

        /** What applies until a society sets its own: 18% on society services above ₹7,500 a flat a month. */
        public static Rates standard() {
            Map<Charge, BigDecimal> percent = new EnumMap<>(Charge.class);
            BigDecimal eighteen = new BigDecimal("18");
            percent.put(Charge.MAINTENANCE, eighteen);
            percent.put(Charge.SINKING_FUND, eighteen);
            percent.put(Charge.PARKING, eighteen);
            percent.put(Charge.OTHER, eighteen);
            percent.put(Charge.WATER, BigDecimal.ZERO);
            percent.put(Charge.PENALTY, BigDecimal.ZERO);
            return new Rates(new BigDecimal("7500"), percent);
        }

        public BigDecimal of(Charge charge) {
            BigDecimal rate = percent.get(charge);
            return rate == null ? BigDecimal.ZERO : rate;
        }
    }

    public record Line(Charge charge, BigDecimal amount, BigDecimal ratePercent) {
    }

    public record Result(List<Line> lines, BigDecimal cgst, BigDecimal sgst) {
        public BigDecimal total() {
            return cgst.add(sgst);
        }
    }

    public static Result compute(Map<Charge, BigDecimal> amounts, Rates rates) {
        List<Line> lines = new ArrayList<>();
        BigDecimal taxable = BigDecimal.ZERO;
        // Lines sharing a rate are added up before rounding, so splitting a charge never changes the tax.
        Map<BigDecimal, BigDecimal> byRate = new TreeMap<>();
        for (Charge charge : Charge.values()) {
            BigDecimal amount = amounts.get(charge);
            if (amount == null || amount.signum() <= 0) continue;
            BigDecimal rate = rates.of(charge);
            lines.add(new Line(charge, amount, rate));
            if (rate.signum() > 0) {
                taxable = taxable.add(amount);
                byRate.merge(rate.stripTrailingZeros(), amount, BigDecimal::add);
            }
        }
        BigDecimal zero = BigDecimal.ZERO.setScale(2);
        if (taxable.signum() == 0 || taxable.compareTo(rates.exemptionLimit()) <= 0) {
            return new Result(lines.stream().map(l -> new Line(l.charge(), l.amount(), BigDecimal.ZERO)).toList(),
                    zero, zero);
        }
        BigDecimal half = zero;
        for (Map.Entry<BigDecimal, BigDecimal> group : byRate.entrySet()) {
            // CGST and SGST are each half the rate.
            half = half.add(group.getValue().multiply(group.getKey())
                    .divide(new BigDecimal("200"), 2, RoundingMode.HALF_UP));
        }
        return new Result(lines, half, half);
    }
}
