package com.manacommunity.api.hrm.dto;

import java.math.BigDecimal;

/** Requests and responses for employees' statutory and bank details, tax declarations and payroll settings. */
public final class HrStatutoryDtos {

    private HrStatutoryDtos() {
    }

    /** Fields left null are not changed. Send an empty string to clear a text field. */
    public record StatutoryProfileRequest(
            String gender,
            String workStateCode,
            String taxRegime,
            Boolean pfApplicable,
            String panNumber,
            String uanNumber,
            String esicNumber,
            String bankAccountName,
            String bankAccountNumber,
            String bankIfsc) {
    }

    /** Sensitive numbers are masked to their last four characters. */
    public record StatutoryProfileResponse(
            Long employeeId,
            String gender,
            String workStateCode,
            String taxRegime,
            Boolean pfApplicable,
            String panMasked,
            String uanNumber,
            String esicNumber,
            String bankAccountName,
            String bankAccountMasked,
            String bankIfsc,
            boolean bankDetailsComplete) {
    }

    public record TaxDeclarationRequest(
            String financialYear,
            String taxRegime,
            BigDecimal section80c,
            BigDecimal section80d,
            BigDecimal hraExemption,
            BigDecimal homeLoanInterest,
            BigDecimal otherDeductions) {
    }

    public record TaxDeclarationResponse(
            String financialYear,
            String taxRegime,
            BigDecimal section80c,
            BigDecimal section80d,
            BigDecimal hraExemption,
            BigDecimal homeLoanInterest,
            BigDecimal otherDeductions) {
    }

    public record PayrollSettingsRequest(String payrollStateCode, Boolean pfRestrictToWageCeiling) {
    }

    public record PayrollSettingsResponse(Long organizationId, String payrollStateCode, Boolean pfRestrictToWageCeiling) {
    }
}
