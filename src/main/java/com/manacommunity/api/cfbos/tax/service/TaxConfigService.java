package com.manacommunity.api.cfbos.tax.service;

import com.manacommunity.api.cfbos.shared.exception.CfbosResourceNotFoundException;
import com.manacommunity.api.cfbos.tax.dto.*;
import com.manacommunity.api.cfbos.tax.entity.*;
import com.manacommunity.api.cfbos.tax.repository.*;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.finance.office.CommunityBillingSettings;
import com.manacommunity.api.finance.office.CommunityBillingSettingsRepository;
import com.manacommunity.api.finance.service.CanonicalBillingHelper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class TaxConfigService {

    private final TaxConfigRepository taxConfigRepository;
    private final TaxRateRepository taxRateRepository;
    private final HsnSacCodeRepository hsnSacCodeRepository;
    private final TdsSectionRepository tdsSectionRepository;
    private final CommunityBillingSettingsRepository billingSettings;
    private final CanonicalBillingHelper billingHelper;

    private static final Pattern STATE_CODE = Pattern.compile("[0-9]{2}");

    @Transactional(readOnly = true)
    public TaxConfigDto getTaxConfig(Long communityId) {
        TaxConfigDto dto = toDto(taxConfigRepository.forSociety(communityId).orElseGet(TaxConfig::new));
        if (taxConfigRepository.findByCommunityId(communityId).isEmpty()) {
            // Rates can be shared; a GST number is one society's own.
            dto.setId(null);
            dto.setCommunityStateCode(null);
        }
        dto.setCommunityGstin(billingSettings.findById(communityId).map(CommunityBillingSettings::getGstin).orElse(null));
        dto.setIsGstRegistered(billingHelper.isCommunityGstRegistered(communityId));
        return dto;
    }

    @Transactional
    public TaxConfigDto updateTaxConfig(TaxConfigDto dto, Long communityId, Long userId) {
        // What is left out stays as it was, starting from the shared rates the first time; an empty value clears it.
        TaxConfigDto before = getTaxConfig(communityId);
        String gstin = upper(or(dto.getCommunityGstin(), before.getCommunityGstin()));
        String stateCode = upper(or(dto.getCommunityStateCode(), before.getCommunityStateCode()));
        if (gstin != null && !CanonicalBillingHelper.isValidGstin(gstin)) {
            throw new InvalidInputException("A GSTIN has 15 letters and digits.");
        }
        if (stateCode != null && !STATE_CODE.matcher(stateCode).matches()) {
            throw new InvalidInputException("The GST state code has 2 digits.");
        }
        boolean registered = or(dto.getIsGstRegistered(), before.getIsGstRegistered());

        TaxConfig config = taxConfigRepository.findByCommunityId(communityId)
                .orElseGet(() -> TaxConfig.builder().communityId(communityId).build());
        config.setCommunityGstin(gstin);
        config.setCommunityStateCode(stateCode);
        config.setIsGstRegistered(registered);
        config.setDefaultGstRate(or(dto.getDefaultGstRate(), before.getDefaultGstRate()));
        config.setDefaultCgstRate(or(dto.getDefaultCgstRate(), before.getDefaultCgstRate()));
        config.setDefaultSgstRate(or(dto.getDefaultSgstRate(), before.getDefaultSgstRate()));
        config.setFinancialYearStartMonth(or(dto.getFinancialYearStartMonth(), before.getFinancialYearStartMonth()));
        config.setUpdatedBy(userId);
        taxConfigRepository.save(config);

        // Bills take the number and the registration from the billing settings, so that is where they are kept.
        CommunityBillingSettings billing = billingSettings.findById(communityId)
                .orElseGet(() -> CommunityBillingSettings.builder().communityId(communityId).build());
        billing.setGstin(gstin);
        billing.setGstRegistered(registered);
        billing.setUpdatedAt(LocalDateTime.now());
        billing.setUpdatedBy(userId);
        billingSettings.save(billing);
        return getTaxConfig(communityId);
    }

    private static <T> T or(T given, T before) {
        return given != null ? given : before;
    }

    private static String upper(String value) {
        return Optional.ofNullable(value).map(String::trim).filter(v -> !v.isEmpty()).map(String::toUpperCase).orElse(null);
    }

    @Transactional(readOnly = true)
    public List<TaxRateDto> getAllTaxRates() {
        return taxRateRepository.findByIsActiveTrue().stream()
                .map(this::toDto).toList();
    }

    @Transactional(readOnly = true)
    public List<HsnSacCodeDto> getAllHsnSacCodes() {
        return hsnSacCodeRepository.findAll().stream()
                .map(this::toDto).toList();
    }

    @Transactional
    public HsnSacCodeDto createHsnSacCode(HsnSacCodeDto dto) {
        HsnSacCode entity = HsnSacCode.builder()
                .code(dto.getCode())
                .description(dto.getDescription())
                .codeType(dto.getCodeType())
                .defaultGstRate(dto.getDefaultGstRate())
                .build();
        return toDto(hsnSacCodeRepository.save(entity));
    }

    @Transactional(readOnly = true)
    public List<TdsSectionDto> getAllTdsSections() {
        return tdsSectionRepository.findAll().stream()
                .map(this::toDto).toList();
    }

    private TaxConfigDto toDto(TaxConfig e) {
        return TaxConfigDto.builder()
                .id(e.getId())
                .communityGstin(e.getCommunityGstin())
                .communityStateCode(e.getCommunityStateCode())
                .isGstRegistered(e.getIsGstRegistered())
                .defaultGstRate(e.getDefaultGstRate())
                .defaultCgstRate(e.getDefaultCgstRate())
                .defaultSgstRate(e.getDefaultSgstRate())
                .financialYearStartMonth(e.getFinancialYearStartMonth())
                .build();
    }

    private TaxRateDto toDto(TaxRate e) {
        return TaxRateDto.builder()
                .id(e.getId()).name(e.getName()).taxType(e.getTaxType())
                .rate(e.getRate()).cgstRate(e.getCgstRate())
                .sgstRate(e.getSgstRate()).igstRate(e.getIgstRate())
                .effectiveFrom(e.getEffectiveFrom()).effectiveTo(e.getEffectiveTo())
                .isActive(e.getIsActive()).build();
    }

    private HsnSacCodeDto toDto(HsnSacCode e) {
        return HsnSacCodeDto.builder()
                .id(e.getId()).code(e.getCode()).description(e.getDescription())
                .codeType(e.getCodeType()).defaultGstRate(e.getDefaultGstRate())
                .isActive(e.getIsActive()).build();
    }

    private TdsSectionDto toDto(TdsSection e) {
        return TdsSectionDto.builder()
                .id(e.getId()).sectionCode(e.getSectionCode()).description(e.getDescription())
                .individualRate(e.getIndividualRate()).companyRate(e.getCompanyRate())
                .thresholdAmount(e.getThresholdAmount()).isActive(e.getIsActive()).build();
    }
}
