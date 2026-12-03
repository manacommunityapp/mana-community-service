package com.manacommunity.api.cfbos.tax.engine;

import com.manacommunity.api.cfbos.shared.exception.CfbosResourceNotFoundException;
import com.manacommunity.api.cfbos.tax.dto.GstCalculationResult;
import com.manacommunity.api.cfbos.tax.dto.TdsCalculationResult;
import com.manacommunity.api.cfbos.tax.entity.TdsSection;
import com.manacommunity.api.cfbos.tax.repository.TdsSectionRepository;
import com.manacommunity.api.finance.service.CanonicalBillingHelper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;

@Service
@RequiredArgsConstructor
public class TaxEngine {

    private final TdsSectionRepository tdsSectionRepository;

    /**
     * Applies Indian RWA Notification 12/2017 Entry 77 GST rules:
     * <ul>
     *   <li>Pure-agent municipal/water pass-through lines are excluded from GST.</li>
     *   <li>If the unit's monthly taxable maintenance total is &le; ₹7,500, entire maintenance is GST-exempt.</li>
     *   <li>If &gt; ₹7,500 and the society is GST-registered, 18% (9% CGST + 9% SGST) applies on the line amount.</li>
     * </ul>
     */
    public GstCalculationResult calculateRwaMaintenanceGst(BigDecimal lineAmount,
                                                           BigDecimal monthlyUnitTaxableTotal,
                                                           boolean societyGstRegistered,
                                                           boolean pureAgentPassThrough) {
        BigDecimal safeLine = lineAmount != null ? lineAmount.setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO;
        BigDecimal unitTotal = monthlyUnitTaxableTotal != null ? monthlyUnitTaxableTotal : safeLine;
        if (pureAgentPassThrough || !societyGstRegistered
                || unitTotal.compareTo(CanonicalBillingHelper.RWA_GST_CLIFF_LIMIT) <= 0) {
            return GstCalculationResult.builder()
                    .taxableAmount(safeLine)
                    .cgstRate(BigDecimal.ZERO)
                    .cgstAmount(BigDecimal.ZERO)
                    .sgstRate(BigDecimal.ZERO)
                    .sgstAmount(BigDecimal.ZERO)
                    .igstRate(BigDecimal.ZERO)
                    .igstAmount(BigDecimal.ZERO)
                    .totalTax(BigDecimal.ZERO)
                    .totalAmount(safeLine)
                    .build();
        }
        return calculateGst(safeLine, CanonicalBillingHelper.CGST_RATE_PERCENT, CanonicalBillingHelper.SGST_RATE_PERCENT);
    }

    public GstCalculationResult calculateGst(BigDecimal taxableAmount,
                                              BigDecimal cgstRate,
                                              BigDecimal sgstRate) {
        BigDecimal cgstAmount = taxableAmount
                .multiply(cgstRate)
                .divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);

        BigDecimal sgstAmount = taxableAmount
                .multiply(sgstRate)
                .divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);

        BigDecimal totalTax = cgstAmount.add(sgstAmount);

        return GstCalculationResult.builder()
                .taxableAmount(taxableAmount)
                .cgstRate(cgstRate)
                .cgstAmount(cgstAmount)
                .sgstRate(sgstRate)
                .sgstAmount(sgstAmount)
                .igstRate(BigDecimal.ZERO)
                .igstAmount(BigDecimal.ZERO)
                .totalTax(totalTax)
                .totalAmount(taxableAmount.add(totalTax))
                .build();
    }

    public GstCalculationResult calculateGst(BigDecimal taxableAmount,
                                              String hsnSacCode,
                                              boolean isInterstate) {
        BigDecimal defaultRate = new BigDecimal("18.00");
        if (isInterstate) {
            BigDecimal igstRate = defaultRate;
            BigDecimal igstAmount = taxableAmount.multiply(igstRate).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
            return GstCalculationResult.builder()
                    .taxableAmount(taxableAmount)
                    .cgstRate(BigDecimal.ZERO)
                    .cgstAmount(BigDecimal.ZERO)
                    .sgstRate(BigDecimal.ZERO)
                    .sgstAmount(BigDecimal.ZERO)
                    .igstRate(igstRate)
                    .igstAmount(igstAmount)
                    .totalTax(igstAmount)
                    .totalAmount(taxableAmount.add(igstAmount))
                    .build();
        } else {
            BigDecimal halfRate = defaultRate.divide(new BigDecimal("2"), 2, RoundingMode.HALF_UP);
            BigDecimal halfAmount = taxableAmount.multiply(halfRate).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
            BigDecimal totalTax = halfAmount.add(halfAmount);
            return GstCalculationResult.builder()
                    .taxableAmount(taxableAmount)
                    .cgstRate(halfRate)
                    .cgstAmount(halfAmount)
                    .sgstRate(halfRate)
                    .sgstAmount(halfAmount)
                    .igstRate(BigDecimal.ZERO)
                    .igstAmount(BigDecimal.ZERO)
                    .totalTax(totalTax)
                    .totalAmount(taxableAmount.add(totalTax))
                    .build();
        }
    }

    public TdsCalculationResult calculateTds(BigDecimal grossAmount,
                                              String tdsSectionCode,
                                              String payeeType) {
        TdsSection section = tdsSectionRepository.findBySectionCode(tdsSectionCode)
                .orElseThrow(() -> new CfbosResourceNotFoundException("TDS Section " + tdsSectionCode, 0L));

        if (section.getThresholdAmount() != null
                && grossAmount.compareTo(section.getThresholdAmount()) < 0) {
            return TdsCalculationResult.builder()
                    .grossAmount(grossAmount)
                    .tdsSection(tdsSectionCode)
                    .tdsRate(BigDecimal.ZERO)
                    .tdsAmount(BigDecimal.ZERO)
                    .netAmount(grossAmount)
                    .build();
        }

        BigDecimal rate = "INDIVIDUAL".equalsIgnoreCase(payeeType)
                ? section.getIndividualRate()
                : section.getCompanyRate();

        BigDecimal tdsAmount = grossAmount
                .multiply(rate)
                .divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);

        return TdsCalculationResult.builder()
                .grossAmount(grossAmount)
                .tdsSection(tdsSectionCode)
                .tdsRate(rate)
                .tdsAmount(tdsAmount)
                .netAmount(grossAmount.subtract(tdsAmount))
                .build();
    }
}
