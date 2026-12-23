package com.manacommunity.api.hrm.service;

import com.manacommunity.api.hrm.dto.HrStatutoryDtos.PayrollSettingsRequest;
import com.manacommunity.api.hrm.dto.HrStatutoryDtos.PayrollSettingsResponse;
import com.manacommunity.api.hrm.dto.HrStatutoryDtos.StatutoryProfileRequest;
import com.manacommunity.api.hrm.dto.HrStatutoryDtos.StatutoryProfileResponse;
import com.manacommunity.api.hrm.dto.HrStatutoryDtos.TaxDeclarationRequest;
import com.manacommunity.api.hrm.dto.HrStatutoryDtos.TaxDeclarationResponse;
import com.manacommunity.api.hrm.entity.HrEmployee;
import com.manacommunity.api.hrm.entity.HrOrganization;
import com.manacommunity.api.hrm.entity.HrTaxDeclaration;
import com.manacommunity.api.hrm.repository.HrEmployeeRepository;
import com.manacommunity.api.hrm.repository.HrOrganizationRepository;
import com.manacommunity.api.hrm.repository.HrTaxDeclarationRepository;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Employees' statutory and bank details, their yearly tax declarations, and the organisation's payroll settings. */
@Service
public class HrStatutoryProfileService {

    private static final Pattern PAN = Pattern.compile("[A-Z]{5}[0-9]{4}[A-Z]");
    private static final Pattern IFSC = Pattern.compile("[A-Z]{4}0[A-Z0-9]{6}");
    private static final Pattern ACCOUNT = Pattern.compile("[0-9]{6,18}");
    private static final Pattern UAN = Pattern.compile("[0-9]{12}");
    private static final Pattern ESIC = Pattern.compile("[0-9]{10}|[0-9]{17}");
    private static final Pattern STATE = Pattern.compile("[A-Z]{2}");
    private static final Pattern FY = Pattern.compile("(\\d{4})-(\\d{2})");
    private static final Set<String> GENDERS = Set.of("MALE", "FEMALE", "OTHER");
    private static final Set<String> REGIMES = Set.of(IndianPayrollCalculator.REGIME_NEW, IndianPayrollCalculator.REGIME_OLD);

    private final HrEmployeeRepository employeeRepository;
    private final HrOrganizationRepository organizationRepository;
    private final HrTaxDeclarationRepository declarationRepository;

    public HrStatutoryProfileService(HrEmployeeRepository employeeRepository,
                                     HrOrganizationRepository organizationRepository,
                                     HrTaxDeclarationRepository declarationRepository) {
        this.employeeRepository = employeeRepository;
        this.organizationRepository = organizationRepository;
        this.declarationRepository = declarationRepository;
    }

    @Transactional(readOnly = true)
    public StatutoryProfileResponse getProfile(Long orgId, Long employeeId) {
        return toResponse(requireEmployee(orgId, employeeId));
    }

    @Transactional
    public StatutoryProfileResponse updateProfile(Long orgId, Long employeeId, StatutoryProfileRequest req) {
        HrEmployee emp = requireEmployee(orgId, employeeId);
        if (req.gender() != null) emp.setGender(optional(req.gender(), GENDERS::contains, "gender must be MALE, FEMALE or OTHER"));
        if (req.workStateCode() != null) emp.setWorkStateCode(optional(req.workStateCode(), v -> STATE.matcher(v).matches(),
                "workStateCode must be a two-letter state code such as TG"));
        if (req.taxRegime() != null) emp.setTaxRegime(required(req.taxRegime(), REGIMES::contains, "taxRegime must be NEW or OLD"));
        if (req.pfApplicable() != null) emp.setPfApplicable(req.pfApplicable());
        if (req.panNumber() != null) emp.setPanNumber(optional(req.panNumber(), v -> PAN.matcher(v).matches(), "panNumber is not a valid PAN"));
        if (req.uanNumber() != null) emp.setUanNumber(optional(req.uanNumber(), v -> UAN.matcher(v).matches(), "uanNumber must be 12 digits"));
        if (req.esicNumber() != null) emp.setEsicNumber(optional(req.esicNumber(), v -> ESIC.matcher(v).matches(), "esicNumber must be 10 or 17 digits"));
        if (req.bankAccountName() != null) emp.setBankAccountName(req.bankAccountName().isBlank() ? null : req.bankAccountName().trim());
        if (req.bankAccountNumber() != null) emp.setBankAccountNumber(optional(req.bankAccountNumber().replace(" ", ""),
                v -> ACCOUNT.matcher(v).matches(), "bankAccountNumber must be 6 to 18 digits"));
        if (req.bankIfsc() != null) emp.setBankIfsc(optional(req.bankIfsc(), v -> IFSC.matcher(v).matches(), "bankIfsc is not a valid IFSC"));
        return toResponse(employeeRepository.save(emp));
    }

    @Transactional(readOnly = true)
    public TaxDeclarationResponse getDeclaration(Long orgId, Long employeeId, String financialYear) {
        HrEmployee emp = requireEmployee(orgId, employeeId);
        String fy = financialYear == null || financialYear.isBlank() ? currentFinancialYear() : validFinancialYear(financialYear);
        HrTaxDeclaration d = declarationRepository.findByEmployeeIdAndFinancialYear(employeeId, fy)
                .orElseGet(() -> HrTaxDeclaration.builder().financialYear(fy).build());
        return toResponse(d, emp.getTaxRegime());
    }

    @Transactional
    public TaxDeclarationResponse saveDeclaration(Long orgId, Long employeeId, TaxDeclarationRequest req) {
        HrEmployee emp = requireEmployee(orgId, employeeId);
        String fy = req.financialYear() == null || req.financialYear().isBlank()
                ? currentFinancialYear() : validFinancialYear(req.financialYear());
        if (req.taxRegime() != null) {
            emp.setTaxRegime(required(req.taxRegime(), REGIMES::contains, "taxRegime must be NEW or OLD"));
            employeeRepository.save(emp);
        }
        HrTaxDeclaration d = declarationRepository.findByEmployeeIdAndFinancialYear(employeeId, fy)
                .orElseGet(() -> HrTaxDeclaration.builder().organizationId(orgId).employeeId(employeeId).financialYear(fy).build());
        if (req.section80c() != null) d.setSection80c(nonNegative(req.section80c(), "section80c"));
        if (req.section80d() != null) d.setSection80d(nonNegative(req.section80d(), "section80d"));
        if (req.hraExemption() != null) d.setHraExemption(nonNegative(req.hraExemption(), "hraExemption"));
        if (req.homeLoanInterest() != null) d.setHomeLoanInterest(nonNegative(req.homeLoanInterest(), "homeLoanInterest"));
        if (req.otherDeductions() != null) d.setOtherDeductions(nonNegative(req.otherDeductions(), "otherDeductions"));
        return toResponse(declarationRepository.save(d), emp.getTaxRegime());
    }

    @Transactional
    public PayrollSettingsResponse updatePayrollSettings(Long orgId, PayrollSettingsRequest req) {
        HrOrganization org = organizationRepository.findById(orgId)
                .orElseThrow(() -> new EntityNotFoundException("Organization not found"));
        if (req.payrollStateCode() != null) org.setPayrollStateCode(optional(req.payrollStateCode(),
                v -> STATE.matcher(v).matches(), "payrollStateCode must be a two-letter state code such as TG"));
        if (req.pfRestrictToWageCeiling() != null) org.setPfRestrictToWageCeiling(req.pfRestrictToWageCeiling());
        HrOrganization saved = organizationRepository.save(org);
        return new PayrollSettingsResponse(saved.getId(), saved.getPayrollStateCode(), saved.getPfRestrictToWageCeiling());
    }

    @Transactional(readOnly = true)
    public PayrollSettingsResponse getPayrollSettings(Long orgId) {
        HrOrganization org = organizationRepository.findById(orgId)
                .orElseThrow(() -> new EntityNotFoundException("Organization not found"));
        return new PayrollSettingsResponse(org.getId(), org.getPayrollStateCode(), org.getPfRestrictToWageCeiling());
    }

    // ---------------------------------------------------------------- helpers

    private HrEmployee requireEmployee(Long orgId, Long employeeId) {
        return employeeRepository.findByIdAndOrganizationId(employeeId, orgId)
                .orElseThrow(() -> new EntityNotFoundException("Employee not found in this organization"));
    }

    static String currentFinancialYear() {
        LocalDate today = LocalDate.now();
        return IndianPayrollCalculator.financialYear(today.getMonthValue(), today.getYear());
    }

    static String validFinancialYear(String value) {
        var m = FY.matcher(value.trim());
        if (!m.matches() || (Integer.parseInt(m.group(1)) + 1) % 100 != Integer.parseInt(m.group(2))) {
            throw new IllegalArgumentException("financialYear must look like 2026-27");
        }
        return value.trim();
    }

    private static BigDecimal nonNegative(BigDecimal value, String field) {
        if (value.signum() < 0) {
            throw new IllegalArgumentException(field + " cannot be negative");
        }
        return value.setScale(2, java.math.RoundingMode.HALF_UP);
    }

    /** Upper-cases and validates; a blank value clears the field. */
    private static String optional(String value, java.util.function.Predicate<String> valid, String message) {
        String v = value.trim().toUpperCase(Locale.ROOT);
        if (v.isEmpty()) {
            return null;
        }
        if (!valid.test(v)) {
            throw new IllegalArgumentException(message);
        }
        return v;
    }

    private static String required(String value, java.util.function.Predicate<String> valid, String message) {
        String v = optional(value, valid, message);
        if (v == null) {
            throw new IllegalArgumentException(message);
        }
        return v;
    }

    private static StatutoryProfileResponse toResponse(HrEmployee e) {
        boolean complete = e.getBankAccountNumber() != null && e.getBankIfsc() != null;
        return new StatutoryProfileResponse(e.getId(), e.getGender(), e.getWorkStateCode(), e.getTaxRegime(),
                e.getPfApplicable(), HrPayrollDocumentService.mask(e.getPanNumber(), 4), e.getUanNumber(),
                e.getEsicNumber(), e.getBankAccountName(), HrPayrollDocumentService.mask(e.getBankAccountNumber(), 4),
                e.getBankIfsc(), complete);
    }

    private static TaxDeclarationResponse toResponse(HrTaxDeclaration d, String regime) {
        return new TaxDeclarationResponse(d.getFinancialYear(), regime, d.getSection80c(), d.getSection80d(),
                d.getHraExemption(), d.getHomeLoanInterest(), d.getOtherDeductions());
    }
}
