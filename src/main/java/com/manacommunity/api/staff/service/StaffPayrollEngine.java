package com.manacommunity.api.staff.service;

import lombok.Builder;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.math.BigDecimal;
import java.math.RoundingMode;

@Service
@RequiredArgsConstructor
public class StaffPayrollEngine {

    private static final BigDecimal PF_RATE = new BigDecimal("0.12");
    private static final BigDecimal PF_CAP = new BigDecimal("1800");
    private static final BigDecimal ESIC_RATE = new BigDecimal("0.0075");
    private static final BigDecimal ESIC_ELIGIBILITY_LIMIT = new BigDecimal("21000");

    @Data @Builder
    public static class PayrollResult {
        private BigDecimal grossSalary;
        private BigDecimal otAmount;
        private BigDecimal allowances;
        private BigDecimal pfDeduction;
        private BigDecimal esicDeduction;
        private BigDecimal tdsDeduction;
        private BigDecimal advanceDeduction;
        private BigDecimal netPayable;
    }

    public PayrollResult calculate(BigDecimal baseSalary, BigDecimal otAmount,
                                   BigDecimal allowances, BigDecimal tds, BigDecimal advances) {
        BigDecimal gross = baseSalary.add(otAmount).add(allowances);
        BigDecimal pf = baseSalary.multiply(PF_RATE).min(PF_CAP).setScale(2, RoundingMode.HALF_UP);
        BigDecimal esic = BigDecimal.ZERO;
        if (gross.compareTo(ESIC_ELIGIBILITY_LIMIT) <= 0) {
            esic = gross.multiply(ESIC_RATE).setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal net = gross.subtract(pf).subtract(esic).subtract(tds).subtract(advances);
        return PayrollResult.builder()
                .grossSalary(gross)
                .otAmount(otAmount)
                .allowances(allowances)
                .pfDeduction(pf)
                .esicDeduction(esic)
                .tdsDeduction(tds)
                .advanceDeduction(advances)
                .netPayable(net.max(BigDecimal.ZERO))
                .build();
    }
}
